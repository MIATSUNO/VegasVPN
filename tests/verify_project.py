#!/usr/bin/env python3
"""Offline structural checks; not a substitute for Android build or device tests."""
from pathlib import Path
import json
import struct
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parent.parent
main = root / 'app/src/main'
a = '{http://schemas.android.com/apk/res/android}'
xmls = list(main.rglob('*.xml'))
for path in xmls:
    ET.parse(path)
print(f'OK: {len(xmls)} XML files parsed')
manifest = ET.parse(main / 'AndroidManifest.xml').getroot()
permissions = [p.get(a + 'name') for p in manifest.findall('uses-permission')]
assert permissions == [
    'android.permission.INTERNET',
    'android.permission.FOREGROUND_SERVICE',
    'android.permission.FOREGROUND_SERVICE_SPECIAL_USE',
]
assert manifest.find('application').get(a + 'usesCleartextTraffic') == 'false'
tor_service = manifest.find(".//service[@%sname='.TorVpnService']" % a)
assert tor_service is not None and tor_service.get(a + 'exported') == 'true'
assert tor_service.get(a + 'permission') == 'android.permission.BIND_VPN_SERVICE'
assert tor_service.get(a + 'foregroundServiceType') == 'specialUse'
assert tor_service.find("intent-filter/action[@%sname='android.net.VpnService']" % a) is not None
assert tor_service.find("property[@%sname='android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE']" % a) is not None
receiver = manifest.find(".//receiver[@%sname='.VegasWidget']" % a)
assert receiver is not None and receiver.get(a + 'exported') == 'true'
assert receiver.find("intent-filter/action[@%sname='android.appwidget.action.APPWIDGET_UPDATE']" % a) is not None
assert receiver.find("meta-data[@%sname='android.appwidget.provider']" % a) is not None
layout = ET.parse(main / 'res/layout/activity_main.xml').getroot()
connect = layout.find(".//Button[@%sid='@+id/connect_button']" % a)
assert connect is not None
# The control stays dynamically usable; the experimental Gate path must remain debug-only.
gate = (main / 'java/br/com/vegas/independente/GateVpn.kt').read_text(encoding='utf8')
assert 'fun canLaunch() = BuildConfig.DEBUG &&' in gate
assert 'fun eligible(row: VpnGateCatalog.Server): Boolean = BuildConfig.DEBUG &&' in gate
tor_button = layout.find(".//Button[@%sid='@+id/tor_connect_button']" % a)
assert tor_button is not None
assert layout.find(".//Button[@%sid='@+id/tor_bridge_button']" % a) is not None
tor_gate = (main / 'java/br/com/vegas/independente/TorVpnAvailability.kt').read_text(encoding='utf8')
assert 'const val isIntegrated: Boolean = true' in tor_gate
assert 'BuildConfig.DEBUG && TorVpnState.engineInitialized' in tor_gate
assert 'podem ocorrer vazamentos' in tor_gate
assert layout.find(".//TextView[@%sid='@+id/tor_engine_notice']" % a) is not None
build = (root / 'app/build.gradle.kts').read_text(encoding='utf8')
assert 'org.torproject.snapshots:onionmasq:1.10.0Beta-SNAPSHOT' in build
assert 'experimental-only' in build and '0.1.0-experimental-tor' in build
service = (main / 'java/br/com/vegas/independente/TorVpnService.kt').read_text(encoding='utf8')
assert 'if (!BuildConfig.DEBUG)' in service, 'Service must enforce the release gate itself'
for source_fact in ('OnionMasq.bindVPNService', 'OnionMasq.setCountryCode(null)',
                    'addRoute("0.0.0.0", 0)', 'addRoute("::", 0)',
                    'addDnsServer("169.254.42.53")', 'addDnsServer("fe80::53")',
                    'tun.detachFd()', 'OnionMasq.start(detachedFd, bridgeLines)',
                    'event.isReadyForTraffic && event.bootstrapPercent == 100',
                    'override fun onRevoke()', 'OnionMasq.stop()',
                    'OnionMasq.unbindVPNService()'):
    assert source_fact in service, f'Missing real Tor service behavior: {source_fact}'
binder = (main / 'java/br/com/vegas/independente/TorVpnServiceBinder.kt').read_text(encoding='utf8')
assert 'ISocketProtect' in binder and 'protect(socket) ?: false' in binder
app_init = (main / 'java/br/com/vegas/independente/VegasApp.kt').read_text(encoding='utf8')
assert 'OnionMasq.init(this)' in app_init
servers = json.loads((main / 'assets/servers.json').read_text(encoding='utf8'))
assert isinstance(servers, list)
assert all(isinstance(s, dict) and isinstance(s.get('name'), str) and s['name'].strip() for s in servers)
print(f'OK: server configuration has {len(servers)} valid entries')
widget = (main / 'java/br/com/vegas/independente/VegasWidget.kt').read_text(encoding='utf8')
assert 'setOnClickPendingIntent(R.id.widget_root, pending)' in widget
assert 'Intent(context, MainActivity::class.java)' in widget
assert 'FLAG_IMMUTABLE' in widget
strings = ET.parse(main / 'res/values/strings.xml').getroot()
assert strings.find("string[@name='widget_status']").text == 'VPN: consulte no aplicativo'
tor_summary = strings.find("string[@name='tor_summary']").text.lower()
assert 'bootstrap real do tor' in tor_summary
assert 'não use para tráfego sensível' in tor_summary
assert 'não haverá fallback silencioso' in strings.find("string[@name='tor_start_warning']").text.lower()
assert manifest.find(".//activity[@%sname='.WidgetConfigActivity']" % a) is not None
info = ET.parse(main / 'res/xml/vegas_widget_info.xml').getroot()
assert info.get(a + 'configure') == 'br.com.vegas.independente.WidgetConfigActivity'
assert info.get(a + 'updatePeriodMillis') == '0'
for status in ('idle', 'loading', 'success', 'failed', 'interrupted'):
    assert strings.find("string[@name='widget_" + status + "']") is not None
assert 'CatalogRepository.state(context)' in widget
assert 'CatalogRepository.refresh' not in widget
activity = (main / 'java/br/com/vegas/independente/MainActivity.kt').read_text(encoding='utf8')
assert 'TorVpnAvailability.canStart()' in activity
assert 'VpnService.prepare(this)' in activity
assert 'ACTION_START' in activity and 'ACTION_STOP' in activity
assert 'startForegroundService(intent)' in activity
assert 'manual_bridge_lines' in activity
assert 'setPositiveButton(R.string.catalog_consent_yes) { _, _ -> CatalogRepository.refresh(applicationContext) }' in activity
assert 'CatalogRepository.addListener(listener)' in activity and 'CatalogRepository.removeListener(listener)' in activity
assert 'server.inspection' in activity and 'profile_has_check' in activity
assert 'server.screeningReasons' in activity
catalog = (main / 'java/br/com/vegas/independente/VpnGateCatalog.java').read_text(encoding='utf8')
validator = (main / 'java/br/com/vegas/independente/VpnGateProfileValidator.java').read_text(encoding='utf8')
assert 'VpnGateProfileValidator.validate(encoded, ip)' in catalog
assert 'public boolean mayConnect() { return false; }' in validator
assert '.chars()' not in validator.replace('String.chars()', '')
assert strings.find("string[@name='profile_screening_incompatible']") is not None
assert strings.find("string[@name='profile_screening_no_finding']") is not None
assert manifest.find('application').get(a + 'allowBackup') == 'false'
assert manifest.find('application').get(a + 'name') == '.VegasApp'
for density, size in [('mdpi',48),('hdpi',72),('xhdpi',96),('xxhdpi',144),('xxxhdpi',192)]:
    data = (main / f'res/drawable-{density}/vegas_launcher.png').read_bytes()
    assert data[:8] == b'\x89PNG\r\n\x1a\n' and struct.unpack('>II', data[16:24]) == (size, size)
print('OK: debug-gated real Tor service, widget wiring, icons and notices')
print('Note: static checks do not compile Kotlin or verify Android behavior.')
