# Estado da integração experimental Onionmasq/Tor

## Resultado atual: integração real no código, ainda não validada

Este worktree contém uma integração experimental com o motor Android Onionmasq publicado pelo Tor Project. Não é stub: há um `VpnService` dedicado que cria TUN com rotas IPv4/IPv6 e DNS, transfere o FD destacado para `OnionMasq.start`, implementa `ISocketProtect` por `VpnService.protect`, observa eventos reais de bootstrap e só exibe conectado após `isReadyForTraffic` e 100%. O ciclo inclui consentimento do Android, notificação de foreground, bridges manuais, parada, limpeza/unbind e revogação. Falhas são reportadas sem fallback para VPN Gate/OpenVPN.

O adapter segue a estrutura de `TorVpnService.kt`, `TorVpnServiceBinder.kt` e `TorApplication.kt` do Tor Project no commit `671f7400984e666747ada08545f71ba41e73e450`; a licença BSD-3-Clause está em `app/src/main/assets/licenses/tor-vpn-BSD-3-Clause.txt`. VPN Gate/OpenVPN continua separado e não é apresentado como Tor.

## Limites e proteção de ativação

- A integração só pode ser iniciada em `debug` e após `OnionMasq.init()` retornar sem erro. A variante `release` mantém o controle desabilitado; todos os artefatos usam nomes/versionamento experimentais. Não publicar nem distribuir.
- O texto de aviso informa que o Tor Project classifica o motor como beta, alerta para possíveis vazamentos e desaconselha tráfego sensível. Túnel e bootstrap real não provam ausência de vazamentos.
- Um Android permite uma única VPN ativa. Após confirmação explícita, iniciar Tor solicita o encerramento dos motores VPN Gate/fixture deste app; não há retomada ou fallback silencioso.
- Bridge manual é opcional. Quando configurada, o próprio app é excluído do túnel para evitar loop, como no app upstream.

## Dependência e verificação pendente

Gradle declara `org.torproject.snapshots:onionmasq:1.10.0Beta-SNAPSHOT` via Sonatype snapshots. Metadata previamente consultada apontou `1.10.0Beta-20261202.162905-13`, mas o snapshot é mutável e o AAR não foi baixado neste worktree, conforme solicitado. Não há checksum/verificação de proveniência, confirmação de ABI, comparação do binário com o commit de origem, auditoria completa das licenças transitivas, build Android, APK ou teste em dispositivo. Os nomes e assinaturas do adapter foram comparados com as chamadas upstream; isso não substitui compilação contra o AAR efetivamente resolvido.

Os testes Python offline verificam XML, manifest, fios de lifecycle e presença dos pontos reais de API; eles não compilam Kotlin nem provam conectividade, segurança, rotas/DNS ou ausência de vazamentos. Antes de qualquer uso mais amplo, fixe e verifique um artefato imutável correspondente, compile em CI, resolva eventuais incompatibilidades de SDK/toolchain, teste consentimento/revogação, VPN concorrente, bootstrap, falhas, IPv4/IPv6/DNS e captura de tráfego em aparelhos reais. Até isso ocorrer, manter estritamente como código experimental não publicável.
