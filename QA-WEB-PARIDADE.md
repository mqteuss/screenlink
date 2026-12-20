# ScreenLink: QA local de paridade PC/Web

## Comandos e isolamento

- Confirme worktree `ScreenLink-Web-paridade`, branch `work/web-paridade` e revisão testada. Não dê `npm ci` em duas pastas ao mesmo tempo. Neste PC o cache npm offline não continha `yocto-queue-0.1.0.tgz`; as dependências já materializadas foram copiadas para o worktree a partir do checkout adjacente com `package-lock.json` SHA-256 idêntico e `npm ls --depth=0` consistente. Nenhum pacote novo foi buscado e não há symlink entre worktrees.
- `npm run build` primeiro. Inclui `tsc --noEmit`, Vite e compressão; o checkout não declara `lint`, então não contabilize um `--if-present` bem-sucedido como análise de lint.
- `npm test` depois do build, pois o servidor precisa de `dist/` para responder à página inicial. `npm run test:screen-network` roda a política de rede no Node; rode no worktree, não numa cópia de código colocada dentro de `node_modules` (Node não remove tipagem de `.ts` ali).
- `node scripts/smoke-web-parity.mjs` usa Chromium/Edge já instalado, um perfil vazio descartável por viewport, servidor no `127.0.0.1` com porta aleatória, CSP com conexão apenas à própria origem e permissões de captura/microfone/câmera bloqueadas. Não registra conta, não usa sessão do usuário e não entra em sala. `SCREENLINK_QA_BROWSER` (caminho absoluto) e `SCREENLINK_QA_DIST` são opcionais.
- A suíte headless lê a interface real de Chamadas em 1440 e 320 CSS px; abre o diálogo, envia código inválido, confere alerta e fecha com Escape retornando o foco. Não equivale a TalkBack, teclado virtual, aparelho móvel, chamada multifluxo nem compartilhamento.

## Equivalências e limites

| Frente | Navegador desktop | Electron Windows | Navegador mobile / Android nativo |
|---|---|---|---|
| Chamadas e entrada | Chamadas deve expor criar/entrar sem duplicar ação; Tab e Escape funcionam no diálogo. Código inválido não navega. | Mesmo fluxo, incluindo janela mínima do app e Windows a 125%/150%. | Mesma intenção em 320 px e 900/901 px, respeitando safe areas e teclado. O app nativo é uma pilha à parte. |
| Reconectar e convites | Erro inicial vence o timeout e não fica aguardando indefinidamente. Convite expira, recusa ACEITE repetido e só confirma quando a entrada realmente ocorre. | Mesmas regras; a recuperação da janela e do bridge não substitui reconexão real. | Web e nativo precisam de observação simultânea dos dois lados, somente em sala/endpoints de teste. |
| Conversa direta | Seleção em ordem, até oito, contador e remoção; falha parcial não perde sufixo, reenviar não duplica; voltar e abrir outra conversa não mistura rascunho/histórico. | SQLite local e anexos seletivos: verificar a mesma experiência, sem confundir backend com política de envio. | Preservar contador, legenda/citação, foco e IME; upload local, recebimento e mídia disponível são três estados diferentes. |
| Sala, tela e som | Mic, compartilhar e sair distinguíveis. Seletor e áudio do sistema dependem de API/permissão/superfície do navegador; confirmar som no receptor. | Ações equivalentes, com seletor de tela/janela integrado e atalhos próprios. Cancelar seletor não encerra sala; fechar compartilhamento não encerra chamada. | Não prometer captura de som para o app nativo que não envia áudio do aparelho. Provar recepção, orientação/fullscreen e retorno do segundo plano separadamente. |
| Visual e acessibilidade | Ver a 1440×900 e largura compacta; leitura/foco independentes de cor; sem clip quando a interface tiver nome longo. | Conferir 920×620, escalas Windows 125%/150%, atalhos e foco sem inserir atalho quando há texto selecionado/editável. | Conferir teclado aberto, 320 px e paisagem; toque, TalkBack, fontes grandes e movimento reduzido exigem aparelho ou recurso equivalente. |

### Electron sem instalar

O runtime 44.3.0 existente foi verificado como parte da árvore copiada. O build web não gera automaticamente um instalador nem comprova o bridge Electron. Os scripts `test:desktop-capture` e `test:desktop-ui` exercitam captura de verdade; não os execute sobre a sessão de trabalho do usuário para validar um visual. Use Windows interativo de teste, perfil temporário, fontes/áudio sintéticos e dois endpoints isolados se estiver autorizado. `desktop:dist` não faz parte desta rodada.

Em cada resultado, registre o commit (e se havia mudanças não commitadas), Node/engine, viewport, cenário, saída e pendências. Nunca publique nem use login, chamada ou dados reais para completar essa matriz.
