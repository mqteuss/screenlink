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

**Fora da alteração:** renderizador óptico da Apple, telas do sistema (por exemplo, consentimento nativo), sinalização, codecs, áudio, armazenamento, mensagens e atualizador. Não foram trocadas funcionalidades do sistema por imitações. Nenhum resultado de compilação prova que a tela compartilhada chegou ao outro participante.

## Validação local da integração

- Base: `651157f` (árvore da versão pública 1.0.22). O bundle com as mudanças foi verificado na revisão de código `4a9fdb8`.
- **Build Web:** TypeScript, Vite e pré-compressão concluídos. O aviso de tamanho do chunk principal também existe na versão base.
- **Aplicativo em Chrome, 1440 e 320 px:** os botões de chamadas abriram o diálogo, a entrada inválida exibiu o erro, Escape devolveu o foco, a seleção de abas e os controles de senha/volume continuaram funcionando.
- **Bundle do aplicativo no Electron 44.3, janelas de 1100 e 360 px:** 20 alternâncias rápidas por largura; no fim a seleção e a pílula coincidiram (0 px de diferença entre centros), sem rolagem horizontal. O seletor de compartilhamento com fontes **sintéticas** permitiu trocar tela/janela e cancelar. Um defeito reproduzido na base deixava Tab escapar do modal. Após a correção, Tab/Shift+Tab ficam no seletor e Escape devolve o foco em movimento normal ou reduzido; nenhum display real foi enumerado ou capturado.
- **Matriz de movimento em Electron:** 2 larguras × 3 preferências (normal, reduzido pelo sistema, desativado no app). Os seis casos passaram: seleção, preferência de rolagem, visor modal com zoom de 1,8×, transição a partir da origem só quando permitida e retorno de foco.
- **Android físico:** o Redmi não estava disponível via ADB. Nenhuma afirmação de FPS ou de recepção de quadros em outro dispositivo se baseia nestes ensaios.

Para repetir o lote desktop com as dependências do projeto já instaladas: `npm run build`, `node scripts/smoke-web-parity.mjs`, `node scripts/test-liquid-motion.mjs` e `npx --no-install electron scripts/test-glass-desktop-picker-focus.mjs`. Os testes usam perfis separados e dados sintéticos.

## Aceite no Redmi e no PC receptor

Usar a candidata lado a lado com o app oficial e dados de teste. Registrar revisão, versões instaladas, taxa de atualização e se o sistema/app está reduzindo movimento. Não atribuir FPS de celular a testes em desktop ou a um build de depuração.

1. Alternar Conversas/Chamadas rapidamente nos dois sentidos. A pílula deve terminar sob a aba real, sem conteúdo antigo recebendo toques, e manter legibilidade com movimento reduzido.
2. Abrir e fechar o menu de ações, Configurações, galeria e visor; com navegação por gesto, iniciar/cancelar o retorno e repetir até o fim. Verificar alvos de toque, foco e retorno ao acionador. Ampliar a foto, testar teclado no desktop e TalkBack no telefone.
3. Com duas pontas de teste, ir à Home e voltar durante a chamada. Confirmar áudio nas duas pontas. Após o consentimento nativo de captura, rolar conteúdo fictício por 10 s e verificar **no PC** que a imagem muda; parar e iniciar novamente. Um primeiro quadro no emissor não vale como recepção.
4. Reconectar, enviar um texto e um anexo pequeno. Enquanto este aguarda, enviar em outra conversa de teste. Confirmar recepção e persistência uma única vez depois de reabrir.
5. Para fluidez, usar a mesma rota, mesma taxa de atualização e builds equivalentes. Medir separadamente gestos da UI e quadros visíveis no receptor. Sem o Redmi e o PC receptor, estes itens continuam pendentes.
