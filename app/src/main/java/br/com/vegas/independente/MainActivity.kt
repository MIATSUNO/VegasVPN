package br.com.vegas.independente

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.app.AlertDialog
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.WeakHashMap
import java.text.DateFormat
import java.util.Date

class MainActivity : Activity() {
    private val listener: () -> Unit = { renderCatalog() }
    private val vpnListener: () -> Unit = { runOnUiThread { renderVpn() } }
    private var awaitingConsent = false
    private var awaitingGateConsent = false
    private var selectedServer: VpnGateCatalog.Server? = null
    private var currentPage = 0
    private val originalTextColors = WeakHashMap<TextView, ColorStateList>()
    private val originalButtonTints = WeakHashMap<Button, ColorStateList?>()
    private fun navigate(page: Int) {
        currentPage = page
        findViewById<android.view.View>(R.id.home_page).visibility = if (page == 0) android.view.View.VISIBLE else android.view.View.GONE
        findViewById<android.view.View>(R.id.servers_page).visibility = if (page == 1) android.view.View.VISIBLE else android.view.View.GONE
        findViewById<android.view.View>(R.id.settings_page).visibility = if (page == 2) android.view.View.VISIBLE else android.view.View.GONE
        listOf(R.id.nav_home, R.id.nav_servers, R.id.nav_settings).forEachIndexed { i, id ->
            findViewById<Button>(id).apply {
                setTextColor(android.graphics.Color.parseColor(if (page == i) "#007D80" else "#303538"))
                isSelected = page == i
            }
        }
        findViewById<android.widget.ScrollView>(R.id.page_scroll).scrollTo(0, 0)
        applyUiTheme()
    }
    private val gateListener: () -> Unit = { runOnUiThread { renderVpn(); renderCatalog() } }
    private val torListener: () -> Unit = { runOnUiThread { renderTor(); renderVpn(); renderCatalog() } }
    private var awaitingTorConsent = false

    private fun renderTor() {
        val active = TorVpnState.isActive
        val bridgeConfigured = getSharedPreferences("tor_vpn", MODE_PRIVATE)
            .getString("manual_bridge_lines", null)?.isNotBlank() == true
        val notice = buildString {
            append(TorVpnAvailability.statusText)
            append("\n\nEstado real: ")
            append(TorVpnState.statusText)
            if (bridgeConfigured) append("\n\nBridge manual configurada; o app Las Vegas será excluído do túnel para evitar loop.")
        }
        findViewById<TextView>(R.id.tor_engine_notice).text = notice
        findViewById<Button>(R.id.tor_connect_button).apply {
            isEnabled = TorVpnAvailability.canStart() || active
            setText(if (active) R.string.tor_disconnect else R.string.tor_connect)
            contentDescription = if (active) "Desconectar sessão Tor experimental" else TorVpnAvailability.statusText
        }
        findViewById<Button>(R.id.tor_bridge_button).isEnabled =
            TorVpnAvailability.canStart() && !active
    }

    private fun onTorButtonClicked() {
        if (TorVpnState.isActive) {
            stopTorService()
            return
        }
        if (!TorVpnAvailability.canStart()) {
            AlertDialog.Builder(this).setTitle(R.string.tor_unavailable)
                .setMessage(TorVpnState.statusText + "\n\n" + TorVpnAvailability.statusText)
                .setPositiveButton(R.string.understood, null).show()
            return
        }
        if (GateVpn.isActive() || FixtureVpn.isActive()) {
            AlertDialog.Builder(this).setMessage("Encerre a outra sessão VPN antes de iniciar o Tor.").setPositiveButton(R.string.understood, null).show()
            return
        }
        AlertDialog.Builder(this).setTitle(R.string.tor_start_title)
            .setMessage(R.string.tor_start_warning)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.tor_start_confirm) { _, _ ->
                try {
                    val consentIntent = VpnService.prepare(this)
                    if (consentIntent == null) startTorAfterConsent()
                    else {
                        awaitingTorConsent = true
                        startActivityForResult(consentIntent, 94)
                    }
                } catch (error: Throwable) {
                    TorVpnState.setFailed("Permissão VPN indisponível: ${error.message ?: error.javaClass.simpleName}")
                    renderTor()
                }
            }.show()
    }

    private fun startTorAfterConsent() {
        // Do not race another service shutdown: wait for a confirmed inactive state.
        if (GateVpn.isActive() || FixtureVpn.isActive() || TorVpnState.isActive) {
            AlertDialog.Builder(this).setMessage("Encerre a outra sessão VPN antes de iniciar o Tor.").setPositiveButton(R.string.understood, null).show()
            return
        }
        TorVpnState.setStarting()
        val intent = android.content.Intent(this, TorVpnService::class.java)
            .setAction(TorVpnService.ACTION_START)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
            else startService(intent)
        } catch (error: Throwable) {
            TorVpnState.setFailed("${getString(R.string.tor_start_error)} ${error.message ?: error.javaClass.simpleName}")
            AlertDialog.Builder(this).setMessage(TorVpnState.statusText)
                .setPositiveButton(R.string.understood, null).show()
        }
        renderTor()
        renderVpn()
    }

    private fun stopTorService() {
        try {
            startService(android.content.Intent(this, TorVpnService::class.java)
                .setAction(TorVpnService.ACTION_STOP))
        } catch (error: Throwable) {
            stopService(android.content.Intent(this, TorVpnService::class.java))
            TorVpnState.setFailed("Falha ao solicitar parada do Onionmasq: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun editTorBridges() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            gravity = android.view.Gravity.TOP
            hint = getString(R.string.tor_bridge_hint)
            setText(getSharedPreferences("tor_vpn", MODE_PRIVATE)
                .getString("manual_bridge_lines", "") ?: "")
        }
        AlertDialog.Builder(this).setTitle(R.string.tor_bridge_title)
            .setMessage(R.string.tor_bridge_hint)
            .setView(input)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.tor_bridge_saved) { _, _ ->
                getSharedPreferences("tor_vpn", MODE_PRIVATE).edit()
                    .putString("manual_bridge_lines", input.text.toString().trim())
                    .apply()
                renderTor()
            }.show()
    }

    /** The neon state is driven only by the real VPN Gate engine, never by the demo fixture. */
    private fun applyUiTheme() {
        val connected = GateVpn.isConnected()
        val green = Color.rgb(0, 255, 0)
        val black = Color.BLACK
        window.statusBarColor = if (connected) black else getColor(R.color.petrol_dark)
        window.navigationBarColor = if (connected) black else getColor(R.color.petrol_dark)
        findViewById<android.view.View>(R.id.app_root).setBackgroundColor(if (connected) black else getColor(R.color.sand))
        findViewById<android.view.View>(R.id.bottom_navigation).setBackgroundColor(if (connected) black else Color.parseColor("#FFFCF7"))
        findViewById<TextView>(R.id.connected_artwork).visibility = if (connected) android.view.View.VISIBLE else android.view.View.GONE
        findViewById<TextView>(R.id.brand_icon).text = if (connected) "⠿" else "✈︎"

        val root = findViewById<android.view.ViewGroup>(R.id.app_root)
        fun recolor(view: android.view.View) {
            if (view is TextView && view.id != R.id.tor_engine_notice) {
                if (!originalTextColors.containsKey(view)) originalTextColors[view] = view.textColors
                if (connected) view.setTextColor(green) else originalTextColors[view]?.let(view::setTextColor)
            }
            if (view is Button && view.id != R.id.tor_connect_button) {
                if (!originalButtonTints.containsKey(view)) originalButtonTints[view] = view.backgroundTintList
                view.backgroundTintList = if (connected && view.id != R.id.connect_button) ColorStateList.valueOf(black) else originalButtonTints[view]
            }
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) recolor(view.getChildAt(i))
            }
        }
        recolor(root)

        val cardIds = intArrayOf(R.id.server_card, R.id.data_usage_card, R.id.recent_history,
            R.id.settings_vpn_card, R.id.settings_widget_card)
        cardIds.forEach { id ->
            findViewById<android.view.View>(id).background = if (connected) connectedCardDrawable() else getDrawable(R.drawable.card)
        }
        val serverList = findViewById<LinearLayout>(R.id.server_list)
        for (i in 0 until serverList.childCount) {
            serverList.getChildAt(i).background = if (connected) connectedCardDrawable() else getDrawable(R.drawable.card)
        }
        findViewById<Button>(R.id.connect_button).setBackgroundResource(
            if (connected) R.drawable.status_ring_connected else R.drawable.status_ring
        )
        listOf(R.id.nav_home, R.id.nav_servers, R.id.nav_settings).forEachIndexed { i, id ->
            findViewById<Button>(id).setTextColor(when {
                connected -> green
                currentPage == i -> Color.parseColor("#007D80")
                else -> Color.parseColor("#303538")
            })
        }
    }

    private fun connectedCardDrawable() = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 18f * resources.displayMetrics.density
        setColor(Color.BLACK)
        setStroke((1 * resources.displayMetrics.density).toInt().coerceAtLeast(1), Color.rgb(0, 255, 0))
    }
    private fun showGate(row: VpnGateCatalog.Server) {
        if (!GateVpn.eligible(row)) {
            AlertDialog.Builder(this).setMessage("Perfil bloqueado: opções não reconhecidas, CA divergente ou parâmetros não suportados. Identidade individual não verificada.").setPositiveButton("OK", null).show(); return
        }
        if (!GateVpn.canLaunch()) {
            AlertDialog.Builder(this).setTitle("Teste indisponível").setMessage("A conexão exige Android 8 ou superior.").setPositiveButton("OK", null).show(); return
        }
        val hash = try { GateVpn.prepare(row) } catch (_: Exception) { return }
        AlertDialog.Builder(this).setTitle("Conexão")
            .setMessage("Servidor ${row.address} • operador declarado: ${row.operator} • logs declarados: ${row.logging}\n\nUso validado em Android: seu IP, DNS ou tráfego podem vazar durante falhas e desconexão. VPN Gate e voluntários podem registrar conexões e metadados. A identidade individual do voluntário NÃO é verificada. \n\nSHA-256 dos bytes exatos do perfil: $hash\n\nContinuar para permissão VPN do Android?")
            .setNegativeButton("Cancelar") { _, _ -> GateVpn.cancelConsent() }
            .setOnCancelListener { GateVpn.cancelConsent() }
            .setPositiveButton("Sim ✈︎") { _, _ ->
                try {
                    GateVpn.approveCandidate()
                    val intent = GateVpn.requestAndroidConsent(this)
                    if (intent == null) startGate() else { awaitingGateConsent=true; startActivityForResult(intent, 93) }
                } catch (_: Exception) { GateVpn.cancelConsent(); AlertDialog.Builder(this).setMessage("Não foi possível solicitar a permissão VPN. Selecione o servidor novamente.").setPositiveButton("OK", null).show() }
            }.show()
    }
    private fun startGate() {
        try { GateVpn.start(applicationContext) }
        catch (_: Exception) { GateVpn.cancelConsent(); AlertDialog.Builder(this).setMessage("Não foi possível iniciar: confira a seleção, o perfil e a permissão VPN do Android. A conexão não foi validada.").setPositiveButton("OK", null).show() }
    }
    private fun requestVpnConsent() {
        try {
            val intent = FixtureVpn.consent(this)
            if (intent == null) startFixture() else { awaitingConsent = true; startActivityForResult(intent, 91) }
        } catch (e: Exception) { awaitingConsent = false; renderVpn() }
    }
    @Deprecated("Permission result API")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode == 92) requestVpnConsent()
    }
    private fun renderVpn() {
        findViewById<TextView>(R.id.vpn_status).text = when {
            TorVpnState.isActive -> "Tor: ${TorVpnState.statusText}"
            FixtureVpn.isActive() -> "Teste local: ${FixtureVpn.state}"
            else -> GateVpn.state
        }
        val gateActive = GateVpn.isActive()
        val fixtureActive = FixtureVpn.isActive()

        if (gateActive || fixtureActive) selectedServer = null
        val serverText = ServerCardText.label(gateActive, fixtureActive, selectedServer?.let { "${it.country} • ${it.address}" })
        findViewById<TextView>(R.id.selected_server).text = serverText
        findViewById<android.view.View>(R.id.server_card).contentDescription = "Servidor: $serverText"
        findViewById<Button>(R.id.connect_button).apply {
            isEnabled = true
            text = if (GateVpn.isActive() || FixtureVpn.isActive() || TorVpnState.isActive) "⏻\nDESCONECTAR" else "⏻\nCONECTAR"
            contentDescription = if (GateVpn.isActive() || FixtureVpn.isActive() || TorVpnState.isActive) "Desconectar sessão VPN" else "Conectar VPN experimental"
        }
        applyUiTheme()
    }
    private fun startFixture() {
        try { FixtureVpn.connect(applicationContext) }
        catch (e: Exception) { AlertDialog.Builder(this).setMessage("Não foi possível iniciar ${e.javaClass.simpleName}").setPositiveButton("OK", null).show() }
        renderVpn()
    }
    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 93 && awaitingGateConsent) {
            awaitingGateConsent=false
            if (resultCode == RESULT_OK) startGate() else GateVpn.cancelConsent()
        }
        if (requestCode == 91 && awaitingConsent) {
            awaitingConsent = false
            if (resultCode == RESULT_OK) startFixture() else renderVpn()
        }
        if (requestCode == 94 && awaitingTorConsent) {
            awaitingTorConsent = false
            if (resultCode == RESULT_OK) startTorAfterConsent() else renderTor()
        }
    }
    
    private fun mostrarIntroducao() {
 val prefs = getSharedPreferences("vegas_intro", MODE_PRIVATE)
 if (prefs.getBoolean("concluida", false)) return

 val tela = layoutInflater.inflate(R.layout.tela_introducao, null)
 addContentView(
 tela,
 android.view.ViewGroup.LayoutParams(
 android.view.ViewGroup.LayoutParams.MATCH_PARENT,
 android.view.ViewGroup.LayoutParams.MATCH_PARENT
 )
 )

 val texto = tela.findViewById<TextView>(R.id.texto_intro)
 val botao = tela.findViewById<Button>(R.id.botao_intro)
 val mensagem = """
 1. Bem-vindo ao Las Vegas VPN - Por Miatsuno! Para configurar um servidor e estabelecer uma conexão, navegue até "servidores" e realize uma busca.

 2. Escolha um servidor compatível e configure a conexão, permita o acesso à VPN.

 3. Na tela inicial, toque em Conectar e aceite a permissão VPN para conceder esse acesso.

 4. Confira o estado da conexão e toque em Desconectar para encerrá-la.5.
 """.trimIndent()

 texto.contentDescription = mensagem
 var posicao = 0

 val digitacao = object : Runnable {
 override fun run() {
 if (!tela.isAttachedToWindow) return
 botao.visibility = android.view.View.VISIBLE
 if (posicao < mensagem.length) {
 posicao++
 texto.text = mensagem.substring(0, posicao)
 texto.postDelayed(this, 18)
 } else {
 botao.text = "Começar"
 }
 }
 }

 botao.setOnClickListener {
 texto.removeCallbacks(digitacao)
 prefs.edit().putBoolean("concluida", true).apply()
 (tela.parent as? android.view.ViewGroup)?.removeView(tela)
 }

 texto.postDelayed(digitacao, 1200)
}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        awaitingTorConsent = savedInstanceState?.getBoolean("awaitingTorConsent") == true
        renderTor()
        val retained = lastNonConfigurationInstance as? VpnGateCatalog.Server
        selectedServer = retained?.takeIf {
            ServerCardText.mayRetain(GateVpn.isActive(), FixtureVpn.isActive(),
                CatalogRepository.results()?.any { row -> row === it } == true)
        }
        awaitingConsent = savedInstanceState?.getBoolean("awaitingConsent") ?: false
        awaitingGateConsent = savedInstanceState?.getBoolean("awaitingGateConsent") ?: false
        findViewById<Button>(R.id.nav_home).setOnClickListener { navigate(0) }
        findViewById<Button>(R.id.nav_servers).setOnClickListener { navigate(1) }
        findViewById<Button>(R.id.nav_settings).setOnClickListener { navigate(2) }
        findViewById<Button>(R.id.menu_button).setOnClickListener { navigate(2) }
        findViewById<android.view.View>(R.id.server_card).setOnClickListener { navigate(1) }
        findViewById<Button>(R.id.tor_connect_button).setOnClickListener { onTorButtonClicked() }
        findViewById<Button>(R.id.tor_bridge_button).setOnClickListener { editTorBridges() }
        findViewById<Button>(R.id.system_vpn).setOnClickListener {
            try { startActivity(android.content.Intent(android.provider.Settings.ACTION_VPN_SETTINGS)) }
            catch (_: android.content.ActivityNotFoundException) {
                AlertDialog.Builder(this).setMessage("Configurações VPN indisponíveis neste aparelho.").setPositiveButton("OK", null).show()
            }
        }
        navigate(savedInstanceState?.getInt("currentPage") ?: 0)
        findViewById<Button>(R.id.connect_button).setOnClickListener {
            if (TorVpnState.isActive) stopTorService()
            else if (GateVpn.isActive()) GateVpn.disconnect()
            else if (FixtureVpn.isActive()) FixtureVpn.disconnect(applicationContext)
            else {
                val selected = selectedServer
                if (selected == null || !GateVpn.eligible(selected)) {
                    selectedServer = null
                    renderVpn()
                    navigate(1)
                } else showGate(selected)
            }
        }
        findViewById<Button>(R.id.refresh_catalog).setOnClickListener {
            AlertDialog.Builder(this).setTitle(R.string.catalog_consent_title)
                .setMessage(R.string.catalog_consent_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.catalog_consent_yes) { _, _ -> CatalogRepository.refresh(applicationContext) }.show()
         }

 mostrarIntroducao()
 }

 override fun onStart() {
     super.onStart()
     CatalogRepository.addListener(listener)
     FixtureVpn.add(vpnListener)
     GateVpn.add(gateListener)
     TorVpnState.addListener(torListener)
     renderTor()
     renderVpn()
     renderCatalog()
 }
 override fun onStop() {
     CatalogRepository.removeListener(listener)
     FixtureVpn.remove(vpnListener)
     GateVpn.remove(gateListener)
     TorVpnState.removeListener(torListener)
     super.onStop()
 }

    override fun onRetainNonConfigurationInstance(): Any? {
        val selected = selectedServer ?: return null
        return selected.takeIf {
            ServerCardText.mayRetain(GateVpn.isActive(), FixtureVpn.isActive(),
                CatalogRepository.results()?.any { row -> row === it } == true)
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("currentPage", currentPage)
        outState.putBoolean("awaitingConsent", awaitingConsent)
        outState.putBoolean("awaitingGateConsent", awaitingGateConsent)
        outState.putBoolean("awaitingTorConsent", awaitingTorConsent)
        super.onSaveInstanceState(outState)
    }
    private fun renderCatalog() {
        val state = CatalogRepository.state(this)
        if (selectedServer != null && CatalogRepository.results()?.none { it === selectedServer } != false && !GateVpn.isActive()) {
            selectedServer = null
            renderVpn()
        }
        val status = findViewById<TextView>(R.id.catalog_status)
        val container = findViewById<LinearLayout>(R.id.server_list)
        findViewById<Button>(R.id.refresh_catalog).isEnabled = state != CatalogState.Status.LOADING
        container.removeAllViews()
        when (state) {
            CatalogState.Status.IDLE -> status.setText(R.string.catalog_initial)
            CatalogState.Status.LOADING -> status.setText(R.string.catalog_loading)
            CatalogState.Status.FAILED -> status.setText(R.string.catalog_error)
            CatalogState.Status.INTERRUPTED -> status.setText(R.string.catalog_interrupted)
            CatalogState.Status.SUCCEEDED -> {
                val rows = CatalogRepository.results()
                if (rows == null) status.setText(R.string.catalog_previous_success)
                else {
                    val time = DateFormat.getDateTimeInstance().format(Date(CatalogRepository.resultTime()))
                    status.text = getString(R.string.catalog_loaded, rows.size, time)
                    if (rows.isEmpty()) addServerLine(container, getString(R.string.catalog_empty))
                    rows.forEach { server ->
                        val note = when (server.inspection) {
                            ProfileInspection.Summary.UNREADABLE -> getString(R.string.profile_unreadable)
                            ProfileInspection.Summary.NO_EXPLICIT_SERVER_CHECK -> getString(R.string.profile_no_check)
                            ProfileInspection.Summary.HAS_SERVER_CHECK -> getString(R.string.profile_has_check)
                        }
                        val preflightFinding = server.screeningReasons.any {
                            it != VpnGateProfileValidator.Reason.ENGINE_UNAVAILABLE &&
                                it != VpnGateProfileValidator.Reason.SERVER_ROLE_NOT_SPECIFIED &&
                                it != VpnGateProfileValidator.Reason.CA_NOT_INDEPENDENTLY_TRUSTED &&
                                it != VpnGateProfileValidator.Reason.RELAY_IDENTITY_UNVERIFIED
                        }
                        val screeningNote = getString(if (preflightFinding) R.string.profile_screening_incompatible else R.string.profile_screening_no_finding)
                        val row = getString(R.string.catalog_row,
                            server.country, server.code, server.address, server.operator, server.logging, server.ping, server.speed) + "\n" + note + "\n" + screeningNote
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            background = if (GateVpn.isConnected()) connectedCardDrawable() else getDrawable(R.drawable.card)
                            val inset = (16 * resources.displayMetrics.density).toInt()
                            setPadding(inset, inset / 2, inset, inset)
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = inset }
                        }
                        container.addView(card)
                        addServerLine(card, row)
                        val select = Button(this)
                        val policyCompatible = CatalogRepository.passedPolicy(server)
                        val eligible = GateVpn.canLaunch() && !GateVpn.isActive() && !FixtureVpn.isActive() && !TorVpnState.isActive && policyCompatible
                        select.text = "Ver observações da triagem"
                        select.setOnClickListener {
                            val reasons = server.screeningReasons.filter { it != VpnGateProfileValidator.Reason.ENGINE_UNAVAILABLE }.map { reasonDescription(it) }.sorted().joinToString("\n• ", prefix = "• ")
                            AlertDialog.Builder(this).setTitle("Servidor ${server.address}")
                                .setMessage("Observações da triagem inicial:\n\n$reasons\n\nA política experimental também verifica a CA, o nome e as cifras. A consulta não estabelece a identidade individual do relay. Esta tela não inicia uma conexão.")
                                .setPositiveButton("Entendi", null).show()
                        }
                        select.isAllCaps = false
                        select.setTextColor(getColor(R.color.petrol))
                        select.background = getDrawable(R.drawable.button_secondary)
                        select.minHeight = (48 * resources.displayMetrics.density).toInt()
                        card.addView(select, LinearLayout.LayoutParams(-1, -2))
                        if (BuildConfig.DEBUG) {
                            val gate = Button(this)
                            gate.text = when {
                                GateVpn.isActive() || FixtureVpn.isActive() || TorVpnState.isActive -> "Encerre a sessão para selecionar"
                                !GateVpn.canLaunch() -> "Teste indisponível neste aparelho"
                                !policyCompatible -> "Perfil incompatível para teste"
                                else -> "Selecionar servidor"
                            }
                            gate.isEnabled = eligible
                            gate.setOnClickListener { selectedServer = server; renderVpn(); navigate(0) }
                            gate.isAllCaps = false
                            gate.background = getDrawable(R.drawable.button_primary)
                            gate.setTextColor(getColorStateList(R.color.button_text))
                            gate.minHeight = (48 * resources.displayMetrics.density).toInt()
                            card.addView(gate, LinearLayout.LayoutParams(-1, -2).apply {
                                topMargin = (8 * resources.displayMetrics.density).toInt()
                            })
                        }
                    }
                }
            }
            else -> status.setText(R.string.catalog_initial)
        }
        applyUiTheme()
    }
    private fun reasonDescription(reason: VpnGateProfileValidator.Reason): String = when (reason) {
        VpnGateProfileValidator.Reason.INVALID_ENCODING -> "Perfil ausente ou codificação inválida."
        VpnGateProfileValidator.Reason.TOO_LARGE -> "Perfil excede os limites."
        VpnGateProfileValidator.Reason.INVALID_TEXT -> "Texto contém caracteres ou codificação inválidos."
        VpnGateProfileValidator.Reason.BAD_SYNTAX -> "Sintaxe ou bloco inválido."
        VpnGateProfileValidator.Reason.UNSUPPORTED_DIRECTIVE -> "Diretiva não permitida pela triagem restritiva."
        VpnGateProfileValidator.Reason.DUPLICATE_DIRECTIVE -> "Diretiva ou bloco duplicado."
        VpnGateProfileValidator.Reason.MISSING_FIELD -> "Campos essenciais ou credenciais inline ausentes."
        VpnGateProfileValidator.Reason.ENDPOINT_MISMATCH -> "Endereço do perfil difere do servidor selecionado."
        VpnGateProfileValidator.Reason.INVALID_CA -> "Certificado CA inválido ou não é CA."
        VpnGateProfileValidator.Reason.INVALID_CLIENT_CERT -> "Certificado de cliente inválido."
        VpnGateProfileValidator.Reason.INVALID_CLIENT_KEY -> "Chave RSA de cliente inválida ou incompatível."
        VpnGateProfileValidator.Reason.CLIENT_KEY_MISMATCH -> "Chave e certificado de cliente não correspondem."
        VpnGateProfileValidator.Reason.CA_NOT_INDEPENDENTLY_TRUSTED -> "CA do perfil não possui âncora de confiança independente."
        VpnGateProfileValidator.Reason.RELAY_IDENTITY_UNVERIFIED -> "Identidade específica do relay não foi estabelecida independentemente."
        VpnGateProfileValidator.Reason.SERVER_ROLE_NOT_SPECIFIED -> "Perfil não exige explicitamente certificado com função de servidor."
        VpnGateProfileValidator.Reason.ENGINE_UNAVAILABLE -> "Triagem histórica não autoriza conexões por si só."
    }
    private fun addServerLine(container: LinearLayout, text: String) {
        val item = TextView(this)
        item.text = text
        item.textSize = 15f
        item.setTextColor(getColor(R.color.petrol_dark))
        val padding = (12 * resources.displayMetrics.density).toInt()
        item.setPadding(0, padding, 0, padding)
        container.addView(item)
    }
}
