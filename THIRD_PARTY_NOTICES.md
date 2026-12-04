# Third-party notices — experimental Tor integration

## Tor Project Android VPN adapter

The experimental `TorVpnService` and `TorVpnServiceBinder` in this worktree adapt the lifecycle and integration pattern of the official Tor VPN app at commit `671f7400984e666747ada08545f71ba41e73e450`:
<https://gitlab.torproject.org/tpo/applications/vpn/-/tree/671f7400984e666747ada08545f71ba41e73e450>

The upstream app is licensed under BSD-3-Clause. Its complete license text is included at `app/src/main/assets/licenses/tor-vpn-BSD-3-Clause.txt` and must accompany any permitted redistribution. The attribution does not imply endorsement by The Tor Project.

## Onionmasq Android engine

Gradle is configured to resolve `org.torproject.snapshots:onionmasq:1.10.0Beta-SNAPSHOT` from Sonatype snapshots. Metadata checked during this evaluation resolved to `1.10.0Beta-20261202.162905-13`; the AAR was not downloaded or bundled in this worktree. A snapshot is mutable: the actual artifact, checksum, source correspondence, native ABIs and complete runtime license notices have not been verified. The previously inspected POM listed Apache-2.0 and MIT and runtime dependencies including Kotlin stdlib 2.2.10, AndroidX annotation/lifecycle, IPtProxy 5.9.0 and Gson 2.15.0; confirm the licenses for the exact resolved graph before any distribution.

## Experimental status

This code is not built or validated on an Android device and is not approved for publication or distribution. The Tor Project upstream describes the software as experimental, warns that it may leak information, and says not to rely on it for sensitive use. VegasVPN makes no claim of leak prevention, anonymity, endorsement, or suitability for sensitive traffic. See `TOR-INTEGRATION-STATUS.md` for the remaining verification gates.
