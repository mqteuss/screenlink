# ScreenLink: avisos de mensagens e ligações em segundo plano

**Base auditada: v1.0.21 (`512ebf5`).** No Android, `android/app/src/main/kotlin/app/screenlink/android/viewmodel/RoomViewModel.kt` consulta convites a cada 4 s e a fila de mensagens a cada ~24 s enquanto a sessão está ativa. Na Web, `src/RoomApp.tsx` consome o relay e os convites; `src/supabaseClient.ts` acessa as tabelas `dm_relay_queue` e `room_invites`. `public/sw.js` só trata cache e `electron/main.mjs` encerra o aplicativo ao fechar a última janela no Windows.

## Implantação em etapas

1. **Com o processo ativo:** notificações nativas opt-in, com sons distintos e configuráveis para DM e convite. Silenciar a conversa já em foco; agrupar e deduplicar DM recebida em mais de um transporte. No Windows, começar pelo app minimizado; fechar para a bandeja é outra opção, explícita, com “Sair” encerrando o processo.
2. **Sem o processo Android ou sem a aba Web:** adicionar FCM no Android e Web Push no *service worker* já existente. Registrar tokens ou assinaturas por conta e instalação autenticadas, atualizar na rotação e revogar no logout. Limitar a fila do servidor a eventos tipados `dm_received` e `call_invite`, criados junto aos registros confirmados de origem; não disparar pelo insert genérico de `dm_relay_queue`, que também carrega reações e avatares cifrados. O consumidor recebe IDs opacos, deduplica por instalação e evento, retenta até a validade e revalida destinatário/preferências. Enviar apenas “Nova mensagem” ou “Ligação recebida” por padrão, sem conteúdo, chaves, código ou token de sala. Ao tocar, o app autenticado sincroniza o conteúdo existente; o convite expira rápido e precisa ser revalidado antes de entrar. Não ligar microfone nem atender automaticamente.
3. **Windows totalmente encerrado:** não confundir bandeja com push remoto. Avaliar WNS com integração nativa e identidade de empacotamento se a necessidade justificar. No Android 13+, respeitar a permissão do sistema; no 14+, usar alerta comum como fallback se a tela cheia não estiver autorizada. Sem sobreposição forçada.

## Matriz de aceite

| Estado | Esperado depois de cada etapa |
| --- | --- |
| App em foco, conversa visível / segundo plano ou PC minimizado | Sem aviso duplicado do chat em foco; em segundo plano, um aviso por evento se a sessão ainda recebe. |
| Android removido dos recentes ou processo recuperado pelo SO / aba Web fechada | Entrega apenas após push configurado, com permissão e suporte do dispositivo/navegador. Testar em Android real com a tela bloqueada e navegador real sem a aba. |
| Android “Forçar parada” / Electron “Sair” / navegador totalmente encerrado | Não prometer entrega: respeitar a parada forçada; Electron precisaria de WNS e Web Push depende do navegador/SO. |
| Dois dispositivos, troca de conta, rede cai, convite expira, sem permissão, som desligado | Sem alertas da conta antiga ou repetidos, sem tocar por convite expirado, sem ignorar a permissão; recuperar mensagens pela sincronização normal. |

Referências: [Firebase para Android](https://firebase.google.com/docs/cloud-messaging/android/receive-messages), [parada forçada no Android](https://developer.android.com/about/versions/15/behavior-changes-all#enhanced-stop-states), [alertas urgentes no Android](https://developer.android.com/develop/ui/views/notifications/time-sensitive), [Web Push](https://developer.mozilla.org/en-US/docs/Web/API/Push_API), [bandeja Electron](https://www.electronjs.org/docs/latest/tutorial/tray), [Windows Push](https://learn.microsoft.com/en-us/windows/apps/windows-app-sdk/notifications/push-notifications/).
