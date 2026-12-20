# Pack de LUTs S25U — look iPhone a partir do Samsung Log

Feito para o **Galaxy S25 Ultra gravando em Samsung Log** (HEVC 10-bit, BT.2020). Todos os LUTs foram gerados em código (Python/numpy), a partir da fórmula oficial do Samsung Log. Nenhum LUT de terceiros foi copiado.

## Qual pasta usar

| Pasta | Entrada | Saída | Quando usar |
|---|---|---|---|
| `1_TudoEmUm_SamsungLog_para_Rec709` | Samsung Log | Rec.709 gama 2.4 | **Padrão.** Um único LUT já faz conversão e look. 33³ para uso geral e celular; 65³ para grade no PC. |
| `2_Variante_Celular_Gama22` | Samsung Log | Rec.709 gama 2.2 | Quando o vídeo vai ser visto sobretudo em celular ou monitor sRGB e o editor **não** gerencia cor (ex.: CapCut). Fica um pouco mais escuro e denso que a versão 2.4 vista no mesmo aparelho. Só existe em 33³. |
| `3_So_Look_entrada_Rec709_da_Base0` | Rec.709 (saída da Base 0) | Rec.709 gama 2.4 | Apps que exigem dois passos. Primeiro a `S25U_00_Base_Neutra`, depois o look. Também funciona em vídeo Rec.709 comum, mas o resultado é aproximado. |

## Os looks

| Nº | Nome | Quando usar |
|---|---|---|
| 00 | Base neutra | Conversão técnica de referência, sem look. Use como ponto de partida para gradear. |
| 01 | **CORINGA iPhone Vivo** (100/70/40%) | Funciona em qualquer cena e perdoa cerca de ±1 stop de erro de exposição. Comece pelo 70%. |
| 02 | Dia / externa vivo | Sol aberto, paisagem, céu: mais contraste e cor. |
| 03 | Interior / luz artificial | LED, tungstênio, fluorescente: segura o laranja, tira o verde, abre as sombras. |
| 04 | Golden hour | Fim de tarde: realce dourado, laranjas ricos. |
| 05 | Noite / cidade | Pretos limpos, menos ruído de cor nas sombras, luzes com rolloff suave. |
| 06 | Retrato / pele | Pessoas em primeiro plano: contraste suave, pele quente e uniforme. |
| 07 | Cinematográfico suave | Meio-tom mais baixo, sombras azul-petróleo leves. |
| 08 | Cinematográfico dramático | Contraste alto, teal & orange controlado. |
| 09 | Filme / analógico | Preto lavado, realce creme, verdes oliva. Bem dessaturado de propósito. |
| 10 | Documentário baixo contraste | Plano e fiel, com muita folga. Bom para gradear por cima. |

## Exposição ideal

O cinza 18% fica no **código 540 (52,8%)** em Samsung Log. É o verde-claro do false color da Samsung.

- **Pele:** de +0,5 a +1 stop acima do cinza (código ~580–620).
- **Zebra em 95%:** é o aviso de que o realce está a cerca de 5,4 stops acima do cinza, perto do clip do sensor.
- **Na dúvida:** prefira errar ½ stop para cima do que para baixo. A sombra do celular é ruidosa.
- **Correções:** exposição e balanço de branco ficam **antes** do LUT, no nó/camada anterior, ainda em Log.

## Como aplicar

**DaVinci Resolve**

1. Copie os `.cube` para a pasta de LUTs do Resolve.
2. Use projeto **sem gerenciamento de cor** (DaVinci YRGB), timeline Rec.709 Gamma 2.4.
3. No nó 1 faça exposição e balanço. No nó 2, clique com o botão direito > LUT > escolha o arquivo.
4. Deixe *Data Levels* em Auto.
5. Se usar Color Space Transform: entrada Rec.2020 / Samsung Log (se o seu Resolve tiver essa opção). Nunca use S-Log3: dá cerca de 1,9 stop de erro.

**Premiere Pro**

- Lumetri > Básico > LUT de entrada: o tudo-em-um 33³ ou 65³.
- Se o Premiere interpretar o clipe como HDR/BT.2020 e mudar a aparência, desative o tone mapping automático ou sobrescreva o espaço de cor do clipe para Rec.709. O LUT precisa receber o sinal Log cru.

**CapCut**

- No computador e na web, importe o `.cube` em Ajustes > LUT e regule a intensidade.
- No celular a importação nem sempre está disponível. A saída é gradear no PC ou aplicar o LUT antes em outro app.
- Use a variante gama 2.2.

**LumaFusion** (iOS, Android, ChromeOS)

- Importa `.cube` e `.3dl`. Use o 33³.

**Blackmagic Camera** (monitoramento)

- O app aceita LUT 3D de **17 e 33 pontos**: use o tudo-em-um **33³**.
- Configurações > LUTs > Import LUT. Ligue *Display LUT*.
- Deixe *Record LUT to Clip* desligado. Segundo fontes, ele nem fica disponível com Samsung Log.

**App Câmera da Samsung** (One UI 8.5)

- Tem pré-visualização de LUT e LUTs embutidos.
- Não confirmei se importa `.cube` próprio.

## Limites honestos

Um LUT é uma transformação de cor **global**. Ele não reproduz o processamento local do iPhone:

- tone mapping por região;
- Smart HDR multi-quadro;
- segmentação de pele e céu;
- redução de ruído.

O pack aproxima o *gosto de cor* do iPhone: pele mais quente e dourada, cores vivas com proteção do que já é saturado, sombras abertas, realces com rolloff suave. Não aproxima o *processamento*.

Os previews usam imagens de teste convertidas para um "Samsung Log simulado", **não** footage real do S25 Ultra. Teste nos seus clipes antes de um trabalho importante.
