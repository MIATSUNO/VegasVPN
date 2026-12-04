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
            AlertDialog.Builder(this)