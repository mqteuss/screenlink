# Movimento do ScreenLink: fontes e validação

Esta proposta adapta padrões de interação do iOS 26 ao Web/Electron e ao Android nativo. O fundo continua AMOLED. O material e as animações do sistema da Apple não foram portados; os controles usam o motor de cada plataforma. Não há biblioteca, shader, imagem, SF Symbol ou código-fonte da Apple ou dos repositórios comunitários incluídos nesta proposta.

## O que foi consultado

| Fonte | Quem publica / o que comprova |
| --- | --- |
| [WWDC25: crie um app em SwiftUI com o novo design](https://developer.apple.com/br/videos/play/wwdc2025/323/) | Apple. Demonstra o design apresentado para iOS 26 no exemplo Landmarks: controles interativos, apresentação a partir de uma origem e transições entre formas. |
| [Landmarks: Building an app with Liquid Glass](https://developer.apple.com/documentation/swiftui/landmarks-building-an-app-with-liquid-glass) | Projeto-fonte para download diretamente da Apple. É uma amostra viva de SwiftUI; a versão atual não é um arquivo congelado do SDK 26. |
| [Aplicação de Liquid Glass a componentes personalizados](https://developer.apple.com/documentation/swiftui/applying-liquid-glass-to-custom-views) | Apple. Descreve reação ao toque/ponteiro, geometria compartilhada para elementos próximos e materialização para elementos sem uma geometria correspondente. |
| [BadgesView.swift no espelho histórico do Landmarks](https://github.com/Swift-Education/LandmarksBuildingAnAppWithLiquidGlass/blob/cb1b4c605fbb144728fc6ea44b97adfb911ce4a1/Landmarks/Landmarks/Views/Badges/BadgesView.swift#L18-L48) | Fonte de amostra da Apple, **republicada pela comunidade** na organização Swift-Education, não um repositório oficial da Apple. O espelho inclui a licença própria de código de exemplo da Apple. A revisão fixa mostra o agrupamento e a identidade das formas. |
| [AndroidLiquidGlass: LiquidButton](https://github.com/Kyant0/AndroidLiquidGlass/blob/28df770f7a7b4e5aec58b3a27e4e242c72739625/app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components/LiquidButton.kt#L42-L109) | Projeto independente de Kyant0 (Apache-2.0); referência para resposta a interação em Compose. Não é implementação oficial do Android nem da Apple. |
| [liquid-glass-react: interação do componente](https://github.com/rdev/liquid-glass-react/blob/ac48eab18d1f7f444ae30002d240cae29c863a21/src/index.tsx#L316-L408) | Projeto independente de rdev (MIT); referência Web para resposta do controle, não um pacote oficial do iOS. |

A equivalência buscada é de comportamento: a pessoa deve poder seguir a seleção, entender de onde surge uma ação e interromper uma transição sem perder o destino. Não se afirma identidade dos pixels, refração ou física privada do sistema. Superfícies opacas continuam protegendo a leitura de mensagens e o vídeo em chamadas.

## Cobertura funcional desta proposta

| Padrão de movimento | Web / Electron | Android / Compose |
| --- | --- | --- |
| Seleção contínua | Indicador de Conversas/Chamadas; seleção compartilhada em Configurações e na galeria. | A mesma progressão governa pílula e páginas de Conversas/Chamadas; o painel que sai perde toque, foco e semântica. Indicador local na galeria. |
| Resposta a toque e abertura de ações | Pressão em ícones e controles; as ações de chamada se separam do botão +; abertura leve de menus e diálogos, sem desfocar toda a janela. | Controles compartilhados respondem à pressão; ações de chamada se abrem a partir do +; avisos de Configurações e superfícies de ação usam materialização. |
| Transição a partir da origem | A foto abre a partir da miniatura quando sua geometria está disponível. O zoom do conteúdo não disputa o mesmo transform que a entrada. | A foto aberta usa a geometria da miniatura quando disponível. O gesto de retorno acompanha o progresso do sistema. |
| Acessibilidade | Redução de movimento pelo sistema ou pelo app, inclusive na rolagem programática. Teclado/foco contido no visor e no seletor de fontes. | Respeita o ajuste de movimento e preserva áreas interativas. Folhas de chamada mantêm gestos e ciclo de vida de Material 3, sem substituição do capturador. |

**Fora da alteração:** renderizador óptico da Apple, telas do sistema (por exemplo, consentimento nativo), sinalização, codecs, áudio, formato do armazenamento, protocolo das mensagens e motor do atualizador. Não foram trocadas funcionalidades do sistema por imitações. Nenhum resultado de compilação prova que a tela compartilhada chegou ao outro participante.

## Inventário do aplicativo completo

| Área | PC e Web | Android |
| --- | --- | --- |
| Primeiro uso e conta | Tutorial com progressão e transições; cadastro e entrada nas Configurações, alternância de modo e retorno de foco. | Entrada de visitante, telas de login/cadastro, modos, feedback e animação do avatar; não há tutorial nativo separado. |
| Navegação principal | Pílula compartilhada, estados vazio/com lista e transição de painéis. | Pílula e painéis governados pelo mesmo progresso; retorno preditivo, cancelamento e exclusão de ações no painel que sai. |
| Iniciar/entrar em chamada | Menu +, código/link, retomada e estados de conexão. | Ações vinculadas à origem, diálogo de código e aviso de convite com progresso real. |
| Chamada ativa e compartilhamento | Barra e controles, troca de painéis, seletor Tela/Janelas com foco; fechar e retornar sem interferir no participante ou no capturador. | Dock, ações e folhas nativas; estados de microfone e compartilhamento, participantes, recebimento, tela cheia e mensagens. |
| Contatos e conversas | Perfil, pedidos/lista de amigos, buscas, respostas, reações, menus, campos de mensagem, anexos e indicação de erros. | Perfil, pedidos/lista, adicionar amigo, conteúdo, anexos, busca, respostas, menus, ações destrutivas, erros e avisos. |
| Galeria, imagem, vídeo | Pílula da galeria, origem medida na miniatura, zoom independente; reprodução e captura continuam nativas. | Pílula da galeria, abertura pela origem quando medida, zoom com dupla batida ou pinça; player preservado. |
| Configurações e superfície especial | Seções, alternâncias, avisos, atalhos, QR, updates, entradas e saídas com teclado. | Áudio, armazenamento, vídeo, contatos, avisos, controles e deslizadores; folhas padrão e estados de atualização preservados. |
| Elementos fora do processo | Permissões e seletores do navegador e fluxo do sistema, janela do SO. | Tela de consentimento do MediaProjection, seletor do sistema, notificações, teclado, navegação e diálogos de permissões. A aparência produzida pelo Android continua nativa. |

**Limite:** inventário da interface controlada pelo app, não uma substituição de cada gesto do sistema. Nenhum enfeite extra foi colocado no conteúdo do vídeo, nas conversas longas ou na tela inteira para simular deslocamento ótico. Revalidar teclado/IME/TalkBack, aumento de fonte, 60/90/120 Hz e cancelamentos no Redmi; a saída do desktop pode ser testada antes com fixture, mas não é prova de gestos, quadros remotos ou persistência no Android.

## Validação local da integração

Base: `651157f` (árvore pública 1.0.22). Web validado no código `b556bda`; Android no código `50f41d4`, que acrescenta somente a correção do teste Compose ao mesmo código Web.

- **Desktop:** TypeScript/Vite/Brotli, smoke no Chrome (1440/320 px) e 20 trocas rápidas em cada janela Electron (1100/360 px). No fim, centro da pílula e aba real coincidiram a 0 px; sem transbordo horizontal. No app real em perfil isolado, tutorial limpo avançou/voltou pelo teclado, o menu + abriu Código ou link, entrada inválida continuou no formulário, atalhos reabriram enquanto a saída corria, e o QR mostrou foco e devolveu ação ao fechar em movimento normal e reduzido.
- **Seletor de compartilhamento:** fontes sintéticas de tela/janela; Tab/Shift+Tab, cancelamento e retorno de foco passaram. A fixture impediu sinalização e mídia, portanto não valida captura real, áudio, chamada ou recepção.
- **Matriz de movimento em Electron:** 2 larguras × 3 preferências (normal, reduzido no sistema, desativado no app). Seis combinações passaram na suíte de seleção, rolagem, zoom, origem modal, guias, teclado, menus e feedback de autenticação sintética; quatro combinações na suíte de conversa (1200 e 360 px normal; 1200 px reduzido no sistema; 360 px desativado no app): 160 linhas de histórico, compositor, anexos, reações, foco e microfone sintético.
- **Android:** 159 testes JVM em 29 suítes, zero falhas, erros ou ignorados. APK de debug e de instrumentação foram compilados. O Redmi não estava disponível via ADB; nenhum desses resultados confirma FPS, gestos físicos, áudio ou vídeo efetivamente recebidos.

Para reproduzir o lote Desktop com as dependências já instaladas: `npm run build`, `node scripts/smoke-web-parity.mjs`, `node scripts/test-liquid-motion.mjs`, `node scripts/test-liquid-chat-motion.mjs` e `npx --no-install electron scripts/test-glass-desktop-picker-focus.mjs`. Para Android, a partir de `android`: `gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest`.

## Aceite no Redmi e no PC receptor

Usar a candidata lado a lado com o app oficial e dados de teste. Registrar revisão, versões instaladas, taxa de atualização e se o sistema/app está reduzindo movimento. Não atribuir FPS de celular a testes em desktop ou a um build de depuração.

1. Alternar Conversas/Chamadas rapidamente nos dois sentidos. A pílula deve terminar sob a aba real, sem conteúdo antigo recebendo toques, e manter legibilidade com movimento reduzido.
2. Abrir e fechar o menu de ações, Configurações, galeria e visor; com navegação por gesto, iniciar/cancelar o retorno e repetir até o fim. Verificar alvos de toque, foco e retorno ao acionador. Ampliar a foto, testar teclado no desktop e TalkBack no telefone.
3. Com duas pontas de teste, ir à Home e voltar durante a chamada. Confirmar áudio nas duas pontas. Após o consentimento nativo de captura, rolar conteúdo fictício por 10 s e verificar **no PC** que a imagem muda; parar e iniciar novamente. Um primeiro quadro no emissor não vale como recepção.
4. Reconectar, enviar um texto e um anexo pequeno. Enquanto este aguarda, enviar em outra conversa de teste. Confirmar recepção e persistência uma única vez depois de reabrir.
5. Para fluidez, usar a mesma rota, mesma taxa de atualização e builds equivalentes. Medir separadamente gestos da UI e quadros visíveis no receptor. Sem o Redmi e o PC receptor, estes itens continuam pendentes.
