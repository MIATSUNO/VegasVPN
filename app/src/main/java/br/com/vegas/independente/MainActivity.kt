package br.com.vegas.independente

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.app.AlertDialog
import android.os.Bundle
import android.widget.Button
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
            if (view is TextView) {
                if (!originalTextColors.containsKey(view)) originalTextColors[view] = view.textColors
                if (connected) view.setTextColor(green) else originalTextColors[view]?.let(view::setTextColor)
            }
            if (view is Button) {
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
        findViewById<TextView>(R.id.vpn_status).text = if (FixtureVpn.isActive()) "Teste local: ${FixtureVpn.state}" else GateVpn.state
        val gateActive = GateVpn.isActive()
        val fixtureActive = FixtureVpn.isActive()

        if (gateActive || fixtureActive) selectedServer = null
        val serverText = ServerCardText.label(gateActive, fixtureActive, selectedServer?.let { "${it.country} • ${it.address}" })
        findViewById<TextView>(R.id.selected_server).text = serverText
        findViewById<android.view.View>(R.id.server_card).contentDescription = "Servidor: $serverText"
        findViewById<Button>(R.id.connect_button).apply {
            isEnabled = true
            text = if (GateVpn.isActive() || FixtureVpn.isActive()) "⏻\nDESCONECTAR" else "⏻\nCONECTAR"
            contentDescription = if (GateVpn.isActive() || FixtureVpn.isActive()) "Desconectar sessão VPN" else "Conectar VPN experimental"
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
 texto.remove