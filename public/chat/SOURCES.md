# Recursos de conversa do ScreenLink

O PC serve estes arquivos em `/chat/`. O aplicativo Android empacota os mesmos arquivos como recursos locais.

## Emojis

- [Unicode Emoji 18.0](https://unicode.org/Public/emoji/latest/emoji-test.txt) fornece a ordem, os grupos, as sequências completas e os componentes.
- Os nomes e as palavras de busca em português vêm dos dados [CLDR](https://github.com/unicode-org/cldr-json) de anotações e anotações derivadas. O nome em inglês também entra na busca. Consulte `UNICODE-LICENSE.txt`.
- `emoji.tsv` usa UTF-8 com quatro colunas separadas por tabulação. Cada linha contém o índice do grupo, a sequência, o nome e os termos de busca.
- [Noto Color Emoji](https://github.com/googlefonts/noto-emoji) fornece a fonte colorida sob a licença em `OFL.txt`.

## Figurinhas

O pacote Gatinhos contém 12 desenhos originais com transparência. As posições em `stickers.txt` correspondem a `cat-0.webp` até `cat-11.webp`. Preserve essa ordem para que o histórico das salas continue exibindo as mesmas figuras.

As conversas diretas enviam WebP com transparência pelo canal de mídia. A biblioteca pessoal de cada conta fica no dispositivo onde foi criada.
