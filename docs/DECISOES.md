# Decisões do projeto (Fase 0 + registro contínuo)

*Criado em 20/12/2026. Cada decisão tem data, motivo e fontes. Legenda de confiança:*

- **[oficial]**: documento ou código-fonte do fabricante (Google/Android, Samsung, ITU).
- **[consenso]**: várias fontes independentes concordam.
- **[isolada]**: uma fonte ou relato de usuário.
- **[hipótese]**: dedução nossa, a confirmar no aparelho (a Sondagem existe para isso).
- **[medido]**: calculado em código neste repositório (testes no CI).

---

## D0. Ambiente de trabalho

- O shell da sessão alcança GitHub, Maven Central, o Gradle Plugin Portal e, depois de liberado, `dl.google.com` (Google Maven + Android SDK) e `developer.samsung.com`. **[medido]**
- Compilação: localmente (Android SDK 36 instalado na sessão) **e** no GitHub Actions. O APK oficial de cada marco é o do Actions.
- O pack `Pack_LUTs_S25U.zip` completo estava acessível. A pasta `codigo/` foi copiada sem alteração para `referencia/codigo/` e é a **fonte da verdade** do motor de cor.

## D1. Base de código (P1): app novo, sem fork do Open Camera

| Critério | (a) Fork do Open Camera | (b) App novo (Camera2 + MediaCodec + GLES) | (c) Outros projetos |
|---|---|---|---|
| Licença | GPL-3.0-or-later [oficial: site/F-Droid] → o repositório inteiro viraria GPL | Apache-2.0 (nosso código) | MotionCam (Apache-2.0, foco RAW vídeo); câmeras de exemplo Google (Apache-2.0) |
| Manutenção | Ativa: 1.56.2 em 2026 [consenso: F-Droid/APKMirror] | (não se aplica) | variável |
| Android 15/16 / One UI | funciona, mas é Java monolítico, UI em Views | Compose + APIs novas (DynamicRangeProfiles, Gainmap, thermal headroom) | (não se aplica) |
| Pipeline de cor | "log" é uma curva de tom sobre vídeo 8-bit; sem LUT 3D em GPU de ponto flutuante | LUT 3D float em GLSL próprio, 10-bit fim a fim | não há editor de LUT 3D em GL de qualidade com licença permissiva |
| Esforço | alto para adaptar (a arquitetura não tem GL no caminho do vídeo) | alto, mas cada peça é a que precisamos | (não se aplica) |

**Decisão: (b) app novo.** O núcleo do produto é o pipeline GL de 10 bits com LUT de ponto flutuante e o motor de cor portado. Nada disso existe no Open Camera, e o fork traria a GPL e uma base Java/Views difícil de evoluir. O Open Camera fica como **referência de comportamento** (quais chaves Camera2 ele usa, contornos para aparelhos Samsung), lida na documentação pública, **sem copiar código**. **Licença do repositório: Apache-2.0.**

Bibliotecas usadas e licenças (todas verificadas):

| Biblioteca | Uso | Licença |
|---|---|---|
| AndroidX (Compose, Activity, Lifecycle, Core) | UI | Apache-2.0 [oficial] |
| AndroidX Media3 ExoPlayer | decodificar vídeo no preview do Estúdio | Apache-2.0 [oficial] |
| kotlinx.serialization, kotlinx.coroutines | JSON, concorrência | Apache-2.0 [oficial] |
| AndroidX Navigation Compose 2.9.3 (rotas tipadas) | navegação | Apache-2.0 [oficial] |
| AndroidX Core SplashScreen 1.2.0 | tela de abertura | Apache-2.0 [oficial] |
| Compose Material 3 1.5.0 (Expressive) + androidx.graphics:graphics-shapes | tema, formas que se transformam | Apache-2.0 [oficial] |
| Ícones: caminhos do Material Icons embutidos como dados (`AppIcons`) | ícones | Apache-2.0 [oficial: google/material-design-icons] |
| Fonte Inter (variável, `res/font/inter_variable.ttf`) | tipografia | SIL Open Font License 1.1 [oficial: google/fonts/ofl/inter] (ver D11) |
| JUnit 4/5, kotlinx-coroutines-test, AndroidX Test | testes | EPL-1.0 (JUnit 4, só testes) / EPL-2.0 (JUnit 5, só testes) / Apache-2.0 |
| Nenhuma biblioteca de terceiros com código nativo | (não se aplica) | (não se aplica) |

## D2. Media3 só para decodificar no preview; efeito de LUT próprio

- `SingleColorLut.createFromBitmap` exige `Bitmap.Config.ARGB_8888`, e `createFromCube` converte o cubo para um bitmap ARGB_8888. **[oficial: código-fonte `androidx/media`, `SingleColorLut.java`]** Ou seja: 8 bits por canal, inadequado para Log 10-bit (bandas nos gradientes).
- O Media3 Transformer, com entrada HDR, entrega aos efeitos cor **linear BT.2020** depois de aplicar a curva que o *container declara* (HLG/PQ). O Samsung Log não é HLG/PQ, e a etiqueta de transferência que a Samsung grava no arquivo **não foi confirmada** em nenhuma fonte **[hipótese: a Sondagem/Estúdio leem e mostram a etiqueta]**. Além disso, o Transformer não gera saída **SDR 10-bit** (só HDR 10-bit ou SDR 8-bit) **[consenso: documentação de HDR do Media3]**.
- **Decisão:** pipeline próprio. No **preview**, o ExoPlayer decodifica para uma `SurfaceTexture` e o nosso shader faz o resto. Na **exportação**, `MediaExtractor` + `MediaCodec` (decoder → SurfaceTexture → GLES 3 → Surface do encoder HEVC Main10) + `MediaMuxer`.
- **LUT na GPU:** textura 3D **RGBA32F** lida com `texelFetch` e interpolação **tetraédrica** no shader. Como `texelFetch` não usa filtragem, `RGBA32F` (obrigatório para amostragem em GLES 3.0) dá precisão total. Fallback: RGBA16F. 33³ = 575 KB e 65³ = 4,4 MB em 32F: custo irrelevante. *(Muda a hipótese de partida "RGBA16F" para RGBA32F, com 16F como fallback.)*
- **Intensidade:** o shader amostra a LUT do look e a da Base 0 e mistura no espaço de código de saída, exatamente como o `build_pack.py` faz com o Coringa 100/70/40%. Assim, mover o slider não exige regerar a LUT.
- **Entrada 10-bit sem perda:** quando o driver expõe `GL_EXT_YUV_target`, o shader lê o Y'CbCr cru (`__samplerExternal2DY2YEXT`) e aplica a matriz BT.2020 NCL e a expansão de faixa limitada→completa ele mesmo, que é a mesma técnica do Media3 para HDR **[oficial: shaders do Media3]**. Sem a extensão, a conversão fica com o driver (pode reduzir a precisão).

## D3. Samsung Log em apps de terceiros (P2): **não há caminho público** → ramo B

- A página oficial "Samsung Log Video" (developer.samsung.com, lida em 20/12/2026) documenta a gravação **apenas no app Câmera da Samsung** (modo Pro Vídeo e modo Vídeo com "Configurações > Formato de vídeo > Log"). Não cita API, SDK, chave Camera2 nem apps de terceiros. Aparelhos: S26/S25/S24, Z Fold 7/6, Z Flip 7/6/7 FE. Codec: HEVC 10-bit (APV só no S26 Ultra). Monitor: zebra 70–100, false color (vermelho = sobre, verde-claro = correto, roxo = sub). **[oficial]**
- O "Samsung Camera SDK" atual é "disponível para fornecedores selecionados" **[oficial: Samsung CamCyclopedia, "Samsung Galaxy Camera Ecosystem"]**. O Blackmagic Camera grava Samsung Log no S25U **[consenso de usuários; changelog cita "Samsung Log calibrated LUTs"]**, provavelmente via esse SDK de parceiro **[hipótese]**. Não há documentação pública de como faz isso, e engenharia reversa está fora das regras do projeto.
- **Decisão (ramo B):**
  1. Botão **"Gravar em Log"** abre o app Câmera da Samsung pelo Intent público `MediaStore.INTENT_ACTION_VIDEO_CAMERA` (com o pacote `com.sec.android.app.camera` quando instalado) e mostra o passo a passo de 4 linhas para ligar o Log. Um Intent **não** ativa o Log nem abre o Pro Vídeo diretamente: não existe extra público para isso **[oficial: documentação de MediaStore; nenhuma extra documentada pela Samsung]**.
  2. O **Estúdio** importa o arquivo e aplica o look (Samsung Log → Rec.709 10-bit).
  3. Na **Câmera própria**: 10-bit **HLG10** pela API padrão (`DynamicRangeProfiles`, Android 13+) quando o aparelho anunciar, convertendo HLG → luz de cena (BT.2100 + nível de referência BT.2408) → domínio Samsung Log → mesmo LUT. Sem HLG10: SDR 8-bit com aviso.
  4. Se um dia a Samsung publicar uma API (ramo A), a matriz de capacidades da Sondagem já tem campo para isso (`samsungLogPublicApi = false`).

## D4. Limites da Samsung para terceiros no S25 Ultra (P2): detectar no aparelho

O que se sabe **antes** da Sondagem:

| Item | O que as fontes dizem | Confiança |
|---|---|---|
| Resolução da principal em apps de terceiros | 12,5 MP (16-em-1 do sensor de 200 MP); 50/200 MP inacessíveis | [consenso de usuários: Samsung Community, fórum Open Camera] |
| `SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION` (Android 12+) | API pública para modo de resolução máxima; o fabricante decide se anuncia | [oficial: Android] / no S25U [hipótese: provavelmente não anunciado] |
| Lentes (ultra, 3×, 5×) | variam por app; em parte expostas só via câmera lógica | [isolada] |
| RAW | relatos de RAW10 com erro e RAW_SENSOR funcionando (MotionCam) | [isolada] |
| 10-bit HLG10 | HLG10 é o perfil obrigatório quando o aparelho anuncia 10-bit | [oficial: AOSP "10-bit camera output"] / no S25U [hipótese] |
| Expert RAW 24 MP | só no app da Samsung | [consenso] |
| Vídeo 24p | sai em 23,88 fps com VFR no app da Samsung | [isolada] |

**Decisão:** nenhum desses itens é assumido. A **Sondagem** (M1) lê tudo de `CameraCharacteristics`/`MediaCodecList` e roda um **auto-teste**: abre cada câmera e tenta cada combinação. O app principal liga ou esconde cada recurso pela matriz salva (`capabilities.json`). Sem relatório, o app detecta tudo sozinho na primeira execução.

## D5. Fotografia computacional (P3)

| Projeto | Licença | Decisão |
|---|---|---|
| timothybrooks/hdr-plus (Halide) | **sem arquivo LICENSE** no repositório; o AUR rotula "custom:MIT" | não reutilizar código; usar só o artigo |
| amonod/hdrplus-python (IPOL) | **AGPL-3.0** [verificado: LICENSE] | não reutilizar (contaminaria tudo); usar só o artigo IPOL |
| martin-marek/hdr-plus-pytorch | **MIT** [verificado: LICENSE] | referência de algoritmo; porte próprio com atribuição se algum trecho for seguido de perto |
| google/libultrahdr | **MIT ou Apache-2.0** [verificado: LICENSE] | **não necessário**: Android 14+ grava Ultra HDR com `Bitmap.setGainmap` + `compress(JPEG)` [oficial: API 34 `Gainmap`] |
| MediaPipe (segmentação) | Apache-2.0 [consenso] | Nível 2; adia (APK +10–20 MB); começa com máscaras por cor/luminância |
| DngCreator | Android [oficial] | usado para salvar DNG |

**Algoritmo de fusão (porte próprio, Kotlin multi-thread, depois GLES compute):** Hasinoff et al., "Burst photography for high dynamic range and low-light imaging on mobile cameras" (SIGGRAPH Asia 2016) e Monod, Delon e Veit, "An Analysis and Implementation of the HDR+ Burst Denoising Method" (IPOL 2021). Fluxo: alinhamento por blocos em pirâmide sobre o canal verde subamostrado → fusão robusta no domínio RAW com pesos pelo modelo de ruído `SENSOR_NOISE_PROFILE` (S·x + O) → demosaic → matrizes de cor do DNG → motor de cor.

## D6. Vídeo (P4)

- **Exportação:** HEVC Main10 com `KEY_COLOR_STANDARD=BT709`, `KEY_COLOR_TRANSFER=SDR_VIDEO`, `KEY_COLOR_RANGE=LIMITED`, entrada por Surface com EGL RGBA1010102. Se o encoder recusar Main10, cai para HEVC 8-bit e avisa. **[oficial: MediaCodec/MediaFormat]** A conversão RGB→YUV na Surface do encoder é feita pelo sistema; se ela é 10-bit de verdade no S25U **[precisa de teste no aparelho]**.
- **fps constante:** a exportação reescreve os timestamps para `n × (1/fps alvo)` (23,976 / 24 / 25 / 29,97 / 30 / 50 / 59,94 / 60). Quadros de VFR são distribuídos pelo instante mais próximo (duplica ou descarta) e o áudio segue o relógio original. Isso corrige o "23,88 VFR" relatado.
- **Bitrate:** padrão = `min(bitrate máx. do encoder, 0,25 bit/pixel/quadro)`, ≈ 50 Mbps em 4K24; opções até o máximo que o `MediaCodecInfo` anunciar.
- **All-intra:** `KEY_I_FRAME_INTERVAL = 0` quando o encoder aceitar **[precisa de teste no aparelho]**.
- **Áudio:** cópia direta (passthrough) das amostras AAC do original no Estúdio; na Câmera, AAC 48 kHz 256 kbps (WAV/PCM 24-bit como nível 2).
- **Térmica:** `PowerManager.getThermalHeadroom` e `addThermalStatusListener` (API 29/30) **[oficial]**: avisa no status MODERATE e pausa o lote em SEVERE.

## D7. Ferramentas e versões

- **AGP 8.13.0 + Gradle 8.14.3 + Kotlin 2.2.21**, compileSdk/targetSdk 36 (Android 16), minSdk 34, só arm64-v8a.
  *Motivo:* combinação estável e conhecida. O AGP 9.x (com Kotlin embutido) exige outra estrutura de build, e a migração fica como pendência sem ganho para o usuário agora.
- Módulos: `core-color` (Kotlin/JVM puro, testável sem Android), `core-gl` (EGL/GLES, shaders, LUT na GPU), `probe`, `studio`, `camera`, `photo`, `app`. *(Acrescentamos `core-gl` à lista original para não duplicar o pipeline GL entre Estúdio e Câmera.)*
- **Assinatura:** o CI gera uma chave própria na primeira execução e a guarda no cache do Actions (`signing-v1`). Nada de segredo no repositório. Se o cache expirar (7 dias sem uso), uma chave nova é gerada e é preciso desinstalar uma vez antes de atualizar. Está documentado no README.
- **Permissões:** `CAMERA`, `RECORD_AUDIO`, `READ_MEDIA_VIDEO`, `READ_MEDIA_IMAGES`, `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PROCESSING`/`_CAMERA`/`_MICROPHONE`, `POST_NOTIFICATIONS`, `WAKE_LOCK` (D9). **Sem `INTERNET`.** Arquivos novos vão para `MediaStore` (sem permissão de escrita).

## D8. Motor de cor em Kotlin (resultado medido)

- Porte linha a linha de `colorlib.py` + `lookengine.py` em `core-color` (Double). Para que o `s` da curva de tom saia idêntico, `brentq` foi portado do C do SciPy.
- Paridade com o Python em 2.846 pontos × 25 casos (11 looks, Coringa 100/70/40, gama 2.4 e 2.2): **ΔE Oklab×100 médio ≈ 4×10⁻¹¹, p99 ≈ 1×10⁻⁹, |Δ| máx. ≈ 2×10⁻⁸** (meta: médio < 0,3, p99 < 1,0). **[medido, testado no CI]**
- Os `.cube` gerados pelo app batem com os do pack até a última casa impressa (|Δ| ≤ 1×10⁻⁶ em 33³ e ≤ 1×10⁻⁵ em 65³). **[medido, testado no CI]**
- Interpolação tetraédrica em Kotlin = `colorlib.apply_lut3d` (|Δ| máx. ≈ 1×10⁻⁷). O GLSL espelha essa função. **[medido]**

---

## D9. Estúdio (M2)

- **Pipeline de exportação próprio** (decodificador → `SurfaceTexture` → shader do look com LUT 65³ → Surface do codificador HEVC → `MediaMuxer`), sem Media3 Transformer. *Motivo:* D2 (o `SingleColorLut` do Media3 é 8-bit). O preview usa ExoPlayer só para decodificar e entregar o quadro ao mesmo shader (LUT 33³). O que você vê no preview é o mesmo shader da exportação, só que com LUT menor.
- **Rotação:** o decodificador aplica `KEY_ROTATION` na Surface de saída, e a matriz do `SurfaceTexture` já traz o giro. É o mesmo caminho do ExoPlayer, que informa `VideoSize` já girado e `unappliedRotationDegrees = 0` a partir da API 21 **[consenso: código do Media3]**. Por isso o shader não gira de novo. **[precisa de teste no aparelho: vídeo em retrato]**
- **Detecção da curva de entrada:** HLG pela etiqueta `COLOR_TRANSFER_HLG`. HEVC 10-bit BT.2020 sem PQ/HLG é tratado como Samsung Log. **[hipótese: a etiqueta exata que a Câmera Samsung grava no Log não foi confirmada; o usuário pode forçar a curva na tela]**. PQ/HDR10 não é suportado ainda (aviso na tela).
- **fps constante:** quadro de origem no instante relativo *t* vai para o slot `round(t × fps)`. Se cair num slot já usado, é descartado. Se pular slots, o quadro anterior é repetido. O áudio é copiado com o mesmo relógio (t − t₀). Assim, 23,88 VFR → 23,976 CFR fica sincronizado.
- **Fallbacks com aviso no resultado:** sem EGL 10-bit → 8-bit; janela 1010102 recusada pela Surface do codificador → render 8-bit dentro do HEVC Main10; sem codificador Main10 no tamanho → HEVC 8-bit; all-intra recusado → GOP de 1 s; áudio que o MP4 não aceite → vídeo sem áudio.
- **Serviço em primeiro plano** `mediaProcessing` (tipo criado no Android 15 para transcodificação **[oficial]**), com fila serial, notificação de progresso, `onTimeout` (limite de 6 h/24 h do tipo) e pausa térmica (SEVERE) dentro do transcodificador.
- **`WAKE_LOCK`** (permissão normal, sem diálogo): um serviço em primeiro plano não impede o CPU de dormir com a tela apagada. Sem ela, a exportação longa pararia. O CI agora tem uma **lista fechada de permissões**: qualquer permissão nova trazida por biblioteca quebra o build. Foi assim que pegamos o `ACCESS_NETWORK_STATE` que o Media3 injeta, removido com `tools:node="remove"`.
- **Ajustes finos** (temperatura, tint, saturação, contraste, realces, pele, céu) alteram os **parâmetros do motor** antes de gerar a LUT, não uma segunda LUT por cima. A cor continua exata e sem banding extra. Para a Base, um conjunto de parâmetros neutros reproduz a Base exatamente (ΔE 0,000 **[testado no CI]**) e recebe os ajustes.
- **Gama do preview = gama da exportação** (2,4 Rec.709 ou 2,2 celular), para o preview não enganar.
- **.cube exportado** (65³, entrada Samsung Log) com a intensidade já misturada nó a nó em código de saída, que é a definição de intensidade do motor. Vai para `Downloads/ProjetoCamera`.
- **Android 14 (API 34):** o tipo `mediaProcessing` não existe; lá a exportação é recusada com aviso (o alvo é Android 15/16). Preview e `.cube` funcionam.
- **Saída:** `Filmes/ProjetoCamera` via MediaStore (`IS_PENDING` até terminar; apagado se falhar ou for cancelado).

## D10. Build: AGP 9.5.3, Gradle 9.9.4, compileSdk 37.2 (20/12/2026)

- O prompt v2 pede Material 3 Expressive **1.5.0 estável**. Ele existe no Google Maven (dez/2026), mas o `aar-metadata` exige **compileSdk 37 (Compose UI 1.13 pede 37.1) e AGP ≥ 9.1.0** **[oficial: META-INF/aar-metadata.properties dos AARs]**. Ficar no 1.4.0 evitaria a migração, mas perderia a API estável pedida.
- **Decisão:** migrar para AGP 9.5.3 (último estável), Gradle 9.9.4, `compileSdk = 37` + `compileSdkMinor = 2` (plataforma `android-37.2`), Compose BOM 2026.12.00. O Kotlin passa a vir do suporte embutido do AGP 9 (o plugin `kotlin-android` foi removido; KGP fica em 2.2.21, versão acima da mínima do AGP 9.5, 2.2.10 **[oficial: POM do AGP]**).
- **targetSdk continua 36** (Android 16). Subir para 37 mudaria comportamentos em tempo de execução sem ganho para o S25U agora.
- O CI instala `platforms;android-37.2` e `build-tools;37.0.0` antes do build.
- Nullability do SDK 37 ficou mais estrita (`MediaCodecInfo.videoCapabilities` passou a ser anulável). Corrigido no Transcoder.

## D11. Fundação de UI (N1, v0.3.0)

- **Módulo `core-ui`:** tema `ProjetoCameraTheme` (`MaterialExpressiveTheme` + `MotionScheme.expressive()`), esquema escuro fixo derivado do âmbar `E8A33D`, esquema claro para Galeria/Mais/Início, componentes (`MorphCard`, `MorphBadge`, `LabeledSlider` com duplo toque e háptico, `ChipRow`, `SectionCard`, `BottomSheetTabs`, `EmptyState`, `Dial`, `BeforeAfterSplit`, `Tag`), `JsonStore` (preferências em JSON no `filesDir`, gravação atômica), `ErrorLog` (`filesDir/erros.log`, 300 linhas), `UiText` (texto de ViewModel sem Context) e `Incoming` (arquivos recebidos de outros apps).
- **Cores:** Estúdio, Foto e Câmera usam sempre o esquema fixo escuro (o preview não pode ser tingido pelo papel de parede). Cor dinâmica só em Início, Galeria e Mais, e só se o usuário ligar em Mais.
- **Navegação:** rotas tipadas `@Serializable`. Barra inferior com Estúdio, Foto, Câmera, Galeria e Mais. **A Início é o destino inicial** e mostra a barra sem item selecionado. O prompt pede a Home viva e a barra com 5 abas; esta é a forma de ter as duas coisas sem uma sexta aba. Foto e Câmera escondem a barra. Com largura ≥ 600 dp, a barra vira `NavigationRail` (medida por `LocalWindowInfo.containerSize`, sem biblioteca extra).
- **Ícones:** em vez do `material-icons-extended` (vários MB; já removido no M1 pelo limite de APK), os caminhos SVG dos ícones Material (Apache-2.0) estão em `AppIcons` e viram `ImageVector` em tempo de execução.
- **Fonte:** Inter variável (SIL OFL 1.1). A regra de licença do projeto (Apache/MIT/BSD) vale para código. Para fonte, o próprio prompt sugere Inter ou Roboto Flex, ambas OFL. A OFL permite embutir em apps, desde que a fonte não seja vendida sozinha. Texto da licença em `docs/licencas/OFL-Inter.txt`.
- **Falhas:** `CrashReporter` grava `cache/relatorios/falha.txt` no `UncaughtExceptionHandler`. Na abertura seguinte o app oferece Compartilhar (share sheet) ou Descartar. Mais > Diagnóstico reúne versão, aparelho, recursos com estado e motivo, últimos erros e o resumo da Sondagem, e compartilha como texto.
- **Arquivos recebidos:** `ACTION_SEND`, `SEND_MULTIPLE` e `VIEW` para vídeo, imagem, `application/octet-stream`, `application/zip` e `application/x-cube`. A classificação usa o nome do arquivo antes do MIME, porque `.cube`, `.zip` e `.dng` costumam chegar como `octet-stream`. Vídeo vai para o Estúdio, foto/DNG/TIFF para a Foto, `.cube`/`.zip` para a biblioteca de LUTs (N2).
- **Exceção registrada à regra "todo texto em strings.xml":** o *conteúdo* dos relatórios técnicos (Sondagem, Diagnóstico, falha) é gerado em código, porque é um documento exportável e não um texto de interface. Os títulos, botões e mensagens dessas telas estão em `strings.xml`.
- `android:largeHeap` **não** foi ligado: nada no N1 justifica. Será medido no N4 (fotos grandes), que já trabalha em faixas.
- **Tela de abertura** pela API `SplashScreen` (core-splashscreen), ícone adaptativo próprio (anel de lente com um cubo de LUT, com camada monocromática para ícones temáticos).

## D12. Estúdio reorganizado (N1)

- `StudioViewModel` guarda o ExoPlayer e a `GlPreviewThread`. Girar a tela não perde clipes, posição, look nem a fila. A Activity também trata `configChanges`.
- **Preferências lembradas** em `filesDir/estudio.json` (`StudioPrefs`): look, intensidade, exposição, entrada, ajustes, gama, visualização, monitores, fps, taxa, 10 bits, só quadros-chave e a aba aberta.
- **Layout:** preview fixo no topo e folha parcialmente expansível com as abas Look, Ajustes, LUTs, Monitor e Exportar. Em telas largas, dois painéis lado a lado. A fila fica numa folha própria.
- **Miniaturas dos looks:** a GPU captura o quadro atual em 160×90 no sinal da fonte (sem look). A CPU converte para Samsung Log (mesma conta do shader, `LookThumbs.toSamsungLog`) e aplica cada look com LUT 17³ tetraédrica e a mistura de intensidade. Sem vídeo, usa uma carta sintética (rampa de cinza de −6 a +6 stops, ColorChecker, peles e céu) gerada em código (`SyntheticChart`). **[testado no CI]**: cinza 18% da carta cai no código 0,528 e a conversão HLG bate com `InputCurve`.
- **Antes/depois:** novo uniform `uSplit` no shader. À esquerda da divisória, em coordenadas de tela, aparece a fonte. A conta de cor não mudou. Toque longo mostra o original inteiro; duplo toque desliga a divisória.

## D13. Fluxo de Git (20/12/2026)

- A branch padrão do repositório **é a própria branch da sessão** (`claude/peaceful-wozniak-rt6v55`; não existe `main`). Um PR "para a branch padrão" teria origem e destino iguais, e o GitHub não permite isso. **Decisão:** os marcos são commitados e enviados direto nessa branch, sem PR. Se o dono criar uma `main`, os próximos marcos passam a abrir PR para ela.
- Tags continuam com o dono (o proxy da sessão recusa). Os comandos estão em `STATUS.md`, seção "Tags a criar pelo dono".

## D14. Biblioteca de LUTs (N2, v0.4.0)

- **Parser próprio** (`CubeParser`, core-color) no lugar do leitor simples do M1. O `Lut3D.readCube` agora delega a ele, e os 15 `.cube` do pack continuam passando no `CubeParityTest`.
  - O que aceita: `TITLE`, `LUT_1D_SIZE` (2 a 65536), `LUT_3D_SIZE` (2 a 129), `DOMAIN_MIN/MAX`, `LUT_1D_INPUT_RANGE`, `LUT_3D_INPUT_RANGE`, comentários, CRLF/LF, espaços e tabs, notação científica.
  - 1D+3D no estilo Resolve: a tabela 1D vem primeiro e é aplicada antes da 3D. O `DOMAIN_*` vale para a primeira tabela; o 3D usa o próprio `INPUT_RANGE` ou 0..1.
  - Vírgula decimal é recusada com erro claro, em vez de ser lida errado.
  - Limites: 96 MB e 20 s. Todo erro sai com código, linha e trecho; nunca como exceção solta.
  - **[testado no CI]**: arquivos truncados, tamanho errado, número inválido, domínio invertido, 1D de 2 pontos, identidade 129³ (2,1 milhões de linhas, cerca de 2 s na JVM do contêiner).
- **Espaço de entrada:** Samsung Log, Apple Log ou HLG para saída (LUT técnico, substitui o look) e Rec.709 para Rec.709 (criativo, entra depois do look). A sugestão vem do nome e do `TITLE`: "apple"+"log" vira Apple Log; "hlg" vira HLG; qualquer "log" vira Samsung Log; o resto, Rec.709. O usuário troca nos chips. Log de outras marcas (S-Log3, V-Log, LogC...) recebe um aviso, porque o app não converte essas curvas **[hipótese: a aparência sai próxima, não igual]**.
- **Pilha sem mexer no shader:** `LutStack` avalia em `Double`, nó a nó, Base/look (com ajustes) e depois até 3 LUTs de usuário, cada uma com sua intensidade, e gera uma única LUT 3D (33³ na prévia, 65³ na exportação). A intensidade global continua sendo a mistura do shader com a Base 0, então a exportação de vídeo, o `.cube` e a prévia mostram a mesma coisa.
  - **Critério de limite:** a saída de cada etapa é limitada a [0, 1] em código de saída, como o motor limita o código final e como um app de cor aplica LUTs em sequência sem faixa estendida.
  - LUT técnico (Log para saída) lê o sinal Log convertido para o seu domínio: Samsung Log → linear de cena → Apple Log ou HLG (BT.2408: branco difuso em 75%).
  - Gama: um LUT Rec.709 recebe o código na gama escolhida (2,4 ou 2,2). Com 2,2 ele vê um sinal um pouco mais claro do que espera **[hipótese de impacto pequeno; padrão 2,4]**.
- **Medido, e diferente da meta do prompt:** a meta "33³ × 65³ com ΔE médio < 0,05" não é alcançável por nenhuma LUT 33³ deste motor.
  - O próprio look sozinho em 33³ difere do 65³ por **ΔE Oklab×100 médio 0,092 (p99 cerca de 0,59) em cores naturais**. Isso inclui os `.cube` 33³ do pack, que são idênticos aos nossos.
  - A pilha acrescenta só cerca de 0,003. O teste passou a garantir que a composição **acrescente menos de 0,05** ao erro da grade e que o total fique abaixo de 0,15 (proteção contra regressão) **[medido]**.
  - Para a exportação vale o 65³. Se o dono quiser a prévia mais fiel, basta subir `PREVIEW_SIZE` para 49³ ao custo de mais tempo de geração.
- **Aceite na JVM:** três LUTs no estilo de terceiros (1D 1024, 33³, 65³) foram importados, compostos em prévia 33³ em **cerca de 60 a 70 ms** e reexportados como `.cube` **[testado no CI]**. A meta de 300 ms no S25U é **[precisa de teste no aparelho]**.
- **Biblioteca** (`LutLibrary`, JVM, `filesDir/luts/` + `index.json`):
  - SHA-256 contra duplicatas.
  - Exclusão vai para uma lixeira, com desfazer por 8 s; a lixeira é esvaziada ao abrir o app.
  - `.zip`: só o nome base da entrada é usado, nunca o caminho, e entradas com `..`, `/` inicial ou `:` são recusadas (zip-slip). Limites de 500 arquivos e 300 MB descompactados. Arquivos que não são `.cube` e lixo do macOS são ignorados **[testado no CI]**.
  - Os 15 `.cube` do pack aparecem como "Incluídos". São gerados pelo motor sob demanda (iguais ao pack, |Δ| ≤ 1e-6) em vez de embutir cerca de 7 MB no APK.
- **Presets do usuário** (`PresetStore`, `filesDir/presets/index.json`): look, intensidade, ajustes, gama e pilha. O `.projetocamera.json` leva junto o texto dos LUTs de usuário da pilha, então funciona em outro aparelho. Os ids são remapeados e as duplicatas reaproveitadas **[testado no CI]**.
  - Os presets aparecem como chips "Meus looks" acima dos controles do look, e não como cartões dentro do carrossel. Um preset não tem miniatura própria fiel: ela teria que compor a pilha inteira para cada um. Os chips também deixam claro o que é do usuário.

## D15. Galeria própria (N3, v0.5.0)

- **Fonte dos itens:** consulta ao `MediaStore.Files` nas pastas do app (`Movies/`, `Pictures/`, `Documents/` e `Download/ProjetoCamera/`, sem `IS_PENDING`), mais um índice próprio `filesDir/galeria.json` com o que o MediaStore não guarda: tipo, grupo do disparo, look, intensidade, ajustes, gama, pilha de LUTs, entrada, origem, fps, resolução, bits, taxa, lente, ISO, velocidade, balanço de branco, EV e favorito.
- **Chave:** `ms:<_ID>`. O `_ID` da tabela `files` do MediaStore é único entre coleções **[oficial: MediaStore.Files]**. Assim, a URI devolvida pelo `insert` (volume `external_primary`) e a da consulta (volume `external`) casam.
- **Reindexação:** arquivo sem metadados (feito pela v0.2.0 ou copiado para as pastas) entra com tipo deduzido pelo nome, MIME e pasta. Metadados cujo arquivo sumiu do MediaStore são apagados ao abrir **[testado no CI]**.
- **Toda saída grava no índice:** Transcoder (vídeo exportado, com a origem para "Abrir no Estúdio") e `.cube`. Câmera e Foto gravam a partir do N4/N5. A Galeria recarrega quando o índice muda, sem reiniciar.
- **Permissão:** nenhuma nova. Arquivos criados pelo próprio app são visíveis sem permissão. Os de uma instalação anterior aparecem se `READ_MEDIA_IMAGES/VIDEO` foi concedida (já pedida). `.cube` de instalação anterior não aparece, porque o Android esconde arquivos que não são mídia de outro dono **[oficial: armazenamento com escopo]**.
- **Miniaturas:** `ContentResolver.loadThumbnail` com cache LRU de 64 MB. `.cube` é desenhado aplicando o LUT à carta sintética. O detalhe decodifica com `ImageDecoder` reduzido ao lado de 2560 px, então nunca carrega 50 ou 200 MP inteiros.
- **Cabeçalho do dia fixo:** a grade escalonada do Compose não tem `stickyHeader`, então o dia do primeiro item visível fica sobreposto no topo.
- **Excluir** usa `MediaStore.createDeleteRequest`, com a confirmação do próprio sistema.
- **"Abrir no Estúdio" e "Revelar de novo"** reabrem a origem (ou o próprio arquivo) e restauram look, intensidade, ajustes, gama e pilha (`Incoming.restore`).
- **Transição compartilhada** da miniatura para o detalhe com `SharedTransitionLayout` + `AnimatedContent`. Grade e detalhe estão na mesma rota, e o voltar preditivo fecha o detalhe.

## D16. Foto: Log + RAW, revelador e fusão (N4, v0.6.0)

- **Módulo `core-image` em Kotlin puro (JVM):** tudo testável sem aparelho.
  - Leitor e escritor TIFF próprios: faixas e blocos (tiles), Deflate com preditor, bits compactados, SubIFDs. A escrita é por faixas e com posição, para caber qualquer tamanho.
  - Decodificador Lossless JPEG (ITU T.81, processo 14) e leitor DNG: CFA 2×2 e LinearRaw, BlackLevel com repetição e deltas, WhiteLevel, LinearizationTable, ActiveArea, DefaultCrop, matrizes, iluminantes, neutro, BaselineExposure, NoiseProfile.
  - **OpcodeList é ignorada, com aviso** (correções de lente e ganho do fabricante não são aplicadas) **[hipótese: diferença pequena no DNG do S25U; vinheta pode aparecer mais]**.
  - O que não suportamos (CFA que não é 2×2, como Quad Bayer cru, e JPEG com perdas dentro do DNG) cai para o `ImageDecoder` do sistema com o aviso "revelado pelo sistema (qualidade menor)".
- **Cor do DNG** pela spec 1.6, cap. 6:
  - matrizes interpoladas pelo inverso do CCT do branco;
  - com ForwardMatrix: XYZ D50 = FM · diag(1/neutro) · câmera;
  - sem ela: CM⁻¹ e Bradford para D50;
  - depois D50 → D65 (Bradford) → BT.2020 linear.
  - **[testado no CI]**: com uma câmera sintética de primárias 709, o cinza 18% sai 0,18 ±0,004 e as cores batem com a conversão 709 → 2020 (±0,01). Temperatura em Kelvin e conta-gotas deixam um cinza sob luz de tungstênio neutro.
- **Demosaic:** interpolação direcional Hamilton-Adams no verde (escolhe horizontal ou vertical pelo menor gradiente) e R/B por diferença de cor. É o núcleo do AHD, sem a etapa de homogeneidade.
  - Medido: **PSNR 47 dB** numa cena sintética **[testado no CI]**.
  - Os realces são "cortados no neutro": depois do balanço, todos os canais param em 1,0, o que evita realce magenta.
- **Foto Log:** luz linear de cena BT.2020 × 2^(EV + BaselineExposure) codificada com a curva Samsung Log do motor.
  - Cinza 18% vai para o **código 540,00/1023** **[testado no CI]**.
  - Sai em TIFF 16 bits (Deflate, preditor, descrição ASCII do espaço, miniatura 8 bits num SubIFD) e em JPEG 8 bits "achatado".
  - **Rotulada em toda parte como imitação fiel da curva**, não o Log do ISP da Samsung **[hipótese até teste no aparelho]**.
- **Revelar** aceita DNG (nosso e do Expert RAW), JPEG/HEIC/Ultra HDR (lidos por faixas com `BitmapRegionDecoder`, nunca a foto inteira de 200 MP em memória) e o TIFF Log do app.
  - Saídas:
    - JPEG Display P3 (o `Bitmap` com espaço de cor P3 grava o ICC);
    - Ultra HDR;
    - TIFF 16 com look em sRGB, Display P3 ou Rec.2020;
    - Foto Log TIFF e JPEG;
    - cópia do DNG.
  - JPEG acima de 64 MP é reduzido com aviso; o TIFF guarda a resolução total.
- **Ultra HDR** (`Bitmap.setGainmap`, API 34):
  - base SDR com o look;
  - mapa de ganho a 1/4 da resolução com log2(HDR/SDR) de 0 a 2 stops;
  - a "versão HDR" é a luz de cena escalada para o cinza 18% ficar onde o SDR o põe.
  
  **[precisa de teste no aparelho: aparência em tela HDR]**.
- **CPU, não GL, no revelador:** a conta de cor fica igual à da prévia e dos testes, e o desempenho medido basta.
  - A prévia é revelada em CPU, com binning, até 1600 px.
  - A exportação usa demosaic completo em faixas paralelas.
  - O prompt pedia GL até 16384 px com CPU de reserva; inverti a ordem porque a CPU já atende e é a mesma matemática testada. Mover para GL fica para quando uma medição no aparelho mostrar necessidade.
- **Fusão de rajada** (reimplementação própria a partir dos artigos, nada do código AGPL):
  - alinhamento em pirâmide de 3 níveis da imagem cinza em meia resolução (quadros 2×2 do CFA, então os deslocamentos mantêm a fase do Bayer);
  - blocos de 32 px em meia resolução;
  - mescla robusta por quadro 2×2, com peso de Tukey pela diferença em relação a c·σ, sendo σ² = S·x + O (NoiseProfile).
  - **[testado no CI]**: o deslocamento conhecido é recuperado em mais de 90% dos blocos, e 4 quadros reduzem o ruído ×1,82 (teórico ×2).
  - **Medido na JVM do contêiner (4 núcleos): 8 × 12,5 MP em 1,2 s** (meta do prompt original: < 5 s no S25U, **[precisa de teste no aparelho]**).
- **`android:largeHeap="true"` ligado:** uma rajada de 8 RAW de 12,5 MP ocupa 200 MB só de quadros (2 bytes/pixel), mais cerca de 100 MB de buffers de alinhamento, acima do heap padrão (cerca de 256 a 512 MB). O número de quadros também se adapta a `Runtime.maxMemory()` (60% do heap, mínimo 2, máximo 12).
- **Captura (Camera2 direto, sem `androidx.camera`):**
  - o CameraX não expõe RAW + controles manuais + `SENSOR_PIXEL_MODE` melhor do que o Camera2 direto, e traria outra dependência;
  - lentes rotuladas pela focal equivalente em 35 mm em relação à principal;
  - modos aparecem só se a lente libera o que precisam (RAW para Log+RAW, Máxima qualidade, Retrato e Noite; resolução máxima maior que o JPEG padrão para Máxima resolução).
  - **Balanço de branco em Kelvin:** no Android 16 usa `COLOR_CORRECTION_MODE_CCT`; antes, calcula ganhos e matriz a partir das próprias matrizes do sensor com a mesma conta do DNG **[precisa de teste no aparelho]**.
  - O DNG sai pelo `DngCreator`, com orientação. A revelação entra numa fila em serviço `mediaProcessing`, com notificação, sem travar o visor.

## D17. Câmera de vídeo (N5, v0.7.0)

- **Formatos só os provados:** a lista vem do auto-teste da Sondagem (resolução × fps × perfil com fps medido ≥ 85% do alvo). Sem Sondagem, usa os formatos declarados pela câmera (4K/1080, até 60 fps) com o aviso "ainda não testados"; 120 fps só aparece se a Sondagem provar.
- **HLG10:**
  - `OutputConfiguration.setDynamicRangeProfile(HLG10)` no preview e na superfície do codificador **[oficial: Camera2 DynamicRangeProfiles]**;
  - HEVC Main10 com etiquetas BT.2020 / HLG / faixa limitada;
  - sem HLG10 provado: HEVC 8 bits SDR com aviso, e o caminho para Log continua sendo a câmera da Samsung (D3).
- **Codificador sem cópia:** `MediaCodec.createPersistentInputSurface()`. O codificador é configurado antes de criar a sessão (a superfície ganha tamanho e formato), a câmera escreve direto nele e, a cada tomada, um codificador novo reaproveita a mesma superfície sem recriar a sessão.
  - Fora da gravação, o pedido repetido só aponta para o preview.
  - Taxa: cerca de 0,25 bit/pixel/quadro em 10 bits (≈ 62 Mb/s em 4K30), limitada ao máximo do codificador.
- **Áudio:** `AudioRecord` (fonte CAMCORDER, 48 kHz estéreo 16 bits) → AAC-LC 256 kb/s, com medidores de pico por canal.
  - O relógio do áudio é alinhado à fonte de timestamp da câmera (`SENSOR_INFO_TIMESTAMP_SOURCE`: BOOTTIME ou MONOTONIC) **[precisa de teste no aparelho: sincronia]**.
  - Sem microfone, grava sem áudio e avisa.
- **Monitor:**
  - o mesmo `LookPipeline` (Y2Y quando a GPU oferece);
  - entrada HLG ou Rec.709 conforme o formato;
  - Look ou Sinal cru;
  - zebra no sinal gravado (92% em HLG, 97% em SDR);
  - falsa cor, histograma em stops e forma de onda.
- **Auto-ETTR** (função pura testada):
  - fica no ISO de maior faixa dinâmica medido pela Sondagem completa;
  - move o obturador em 1/3 de stop até a fração estourada no sinal gravado ficar entre 0,05% e 0,4%;
  - nunca passa de 1/fps; além disso sobe o ISO, e quando sobra luz baixa o ISO antes de mexer no obturador.
  - Sem a Sondagem completa, o botão não aparece e a linha explica como ligar.
- **Serviço `camera|microphone`** fica ativo durante a gravação (notificação com cronômetro). A gravação em si roda no ViewModel do mesmo processo.
- **Térmica:**
  - aviso a partir de MODERATE;
  - em SEVERE a gravação é parada e salva, com aviso.
- **Samsung Log:** o diálogo foi para o módulo `camera` e é usado no Início e na Câmera. "Importar o último vídeo gravado" abre o seletor já em `DCIM/Camera` (`EXTRA_INITIAL_URI`) e manda o arquivo para o Estúdio.

## D18. Acabamento e testes no emulador (N6, v1.0.0)

- **Job `emulador` no CI:** Android 15 (API 35, `google_apis`, x86_64) com KVM, pelo `reactivecircus/android-emulator-runner`.
  - Roda `connectedDebugAndroidTest` (testes em `app/src/androidTest`):
    - as 5 abas, com capturas de tela;
    - recriar a Activity mantendo a aba do Estúdio;
    - importar `.cube` e compor a prévia;
    - Transcoder com vídeo sintético gerado por `MediaCodec`;
    - revelação de DNG e JPEG sintéticos com as saídas na Galeria e a prévia do TIFF.
  - As falhas e o logcat saem no próprio log do job. As capturas e os relatórios vão para o artefato.
  - **Tentativas registradas:**
    1. Falhas reais.
    2. O emulador não tem codificador HEVC. Em vez de pular o teste, o Transcoder ganhou uma alternativa real: H.264 8 bits com aviso quando não há HEVC. O S25U tem HEVC, então lá isso não muda nada.
    3. Erro no próprio teste: o `Application` lia as preferências antes do teste gravá-las.
    4. Verde: os 4 testes passam (run 50687110655).
  - **Medido no emulador** (CPU x86 emulada, não representa o S25U):
    - exportação 0,1× tempo real em H.264 por software;
    - prévia 33³ com LUT importado em cerca de 0,3 s (2,3 s na primeira chamada, aquecimento da JIT).
- **Baseline Profile não gerado:** precisaria de um módulo de macrobenchmark rodando de forma estável no emulador e de mais uma dependência (`profileinstaller`). Fica de fora até a partida a frio no S25U ser medida (meta < 1,5 s, **[precisa de teste no aparelho]**).
- **Capturas do README:** o CI não pode enviar commits, então as capturas ficam no artefato `emulador-capturas-e-relatorios` de cada execução, e o README explica onde achá-las.
- **Tutorial** de 3 cartões na primeira abertura (pode ser revisto em Mais), **Mais > Armazenamento** (tamanho por pasta, limpar cache e relatórios) e **Mais > Sobre** (versão e licenças lidas de `assets/licencas/componentes.json`, uma lista versionada no repositório, com os textos Apache-2.0 e OFL-1.1).
- **Modo claro** segue o sistema em Início, Galeria e Mais. Estúdio, Foto e Câmera ficam sempre escuros (D11).
- **Diagnóstico** lista todos os recursos dos marcos N1 a N5 com estado (disponível, precisa de teste no aparelho, indisponível) e o motivo do que o aparelho esconde.
- **Revisão final:** busca por `TODO`, "em breve" e "Em construção" zerada; textos de interface em `strings.xml` (leituras de ISO e velocidade incluídas); travessões removidos dos documentos.

## D19. Câmera removida: o app vira ateliê de cor (prompt v3, 21/12/2026)

- **Decisão do dono:** a câmera de vídeo e a câmera de foto saem do app. Ficam o Estúdio, as Fotos (editor), a Galeria e a biblioteca de LUTs. Quem grava é a câmera da Samsung (Pro Vídeo em Log, Expert RAW, 200 MP).
- **Motivo, com os dados da Sondagem do aparelho do dono** (SM-S938B, SDK 37, Adreno 830) **[medido]**:
  - RAW para terceiros só em 4080×3060 (12,5 MP);
  - nenhuma resolução máxima exposta (`maxRes` vazio, teste `maxres-jpeg` falhou);
  - Samsung Log sem API pública (D3).
  
  O app nunca alcançaria 50/200 MP nem o Log. A melhor qualidade está em revelar o que a câmera da Samsung grava. As mesmas medidas confirmam o caminho de exportação: HEVC Main10 por hardware (`c2.qti.hevc.encoder`, até 8K30 e 4K120, 160 Mb/s), `GL_EXT_YUV_target` e EGL 10 bits presentes, e AV1 10 bits falhou (não oferecido).
- **O que saiu do código:**
  - módulos `camera` e `core-capture`;
  - a captura do módulo `photo`;
  - a fusão de rajada (servia só à captura);
  - o serviço de gravação;
  - as permissões `RECORD_AUDIO`, `FOREGROUND_SERVICE_CAMERA` e `FOREGROUND_SERVICE_MICROPHONE` (o manifesto e a lista fechada do CI encolheram);
  - `android.hardware.camera.any` passou a não obrigatório.
  
  Os marcos M3 e N5 da v2 (câmera) e a captura do N4 ficam como "removidos por decisão do dono" (D16 e D17 viram histórico). O `DngWriter` continua porque os testes montam DNGs sintéticos com ele.
- **`CAMERA` continua** no manifesto e na lista, só para a Sondagem: ela roda apenas quando o dono toca em "Rodar teste do aparelho" em Mais > Diagnóstico, e a permissão é pedida nessa hora. **Não há mais Sondagem automática na primeira abertura.** Depois do tutorial, o app pede uma única vez notificações (progresso da exportação) e acesso a mídia (arquivos de versões anteriores).
- **Navegação:** 4 abas (Estúdio, Fotos, Galeria, Mais) e trilho lateral em tela larga. Estúdio e Fotos ficam sempre escuros.
- **"Gravar em Samsung Log"** continua (abre a câmera da Samsung) e ganhou "Importar o último vídeo gravado". As Fotos ganharam "Importar a última foto da Samsung", com o seletor aberto em `DCIM/Camera`. O diálogo foi para o `core-ui`.
- **Versões da v3:** v0.3.0 a v1.0.0 já foram atribuídas aos marcos da v2 (commits listados no STATUS), então os marcos da v3 ficam com **N1 v1.1.0, N2 v1.2.0, N3 v1.3.0, N4 v1.4.0 e N5 v2.0.0**, para nenhuma tag apontar para dois commits.
- **PR por marco:** continua impossível, porque a branch padrão é a própria branch da sessão (D13). Os marcos são commitados e enviados direto.

## D20. Fotos: "Deixar em Log", modo Direto e entrada PQ (prompt v3 N2/N3, 21/12/2026)

**Decisões**
- **Log real e pseudo-Log.** A tela diz qual é qual, numa linha:
  - DNG: a luz vem do sensor (revelador próprio, D16). É Log real.
  - Ultra HDR: a base SDR é linearizada e levantada pelo mapa de ganho com a fórmula de `android.graphics.Gainmap` (ISO 21496-1). O branco SDR fica em 1,0 e os realces guardados pela câmera vão acima disso. É Log real até onde o mapa vai. [oficial: fórmula; hipótese: que a câmera da Samsung grave o mapa nesse padrão]
  - JPEG, HEIC, PNG, WebP e TIFF RGB: o arquivo já vem pronto para a tela, então o resultado é pseudo-Log. O cinza sRGB 118 cai no código 540,7 de 1023 [medido no teste JVM]. A cor fica organizada para o LUT, mas não volta o que o arquivo perdeu. [consenso técnico]
- **Curva de tela para linear.** O próprio sistema aplica o perfil ICC do arquivo (`inPreferredColorSpace` = sRGB ou Display P3). Depois vem a curva sRGB e a matriz para BT.2020.
- **"Recuperar realces".**
  - Ganho suave acima do código 0,85 do maior canal, até 2^(1,5·força) no branco. Como o mesmo ganho vale para os três canais, a matiz não muda [medido no teste JVM].
  - O controle aparece só para pseudo-Log.
  - Padrão automático: 50% para JPEG/HEIC SDR e 0 para os outros. Ao abrir uma foto nova, o controle volta ao automático.
  - Não cria detalhe; só dá espaço ao ombro do LUT. [hipótese de utilidade; precisa de teste no aparelho]
- **Modo.**
  - **Log + LUT** é o padrão. Com JPEG, abre com CORINGA 70% e com antes/depois lado a lado; o "antes" é a foto original.
  - **Direto:** sem Log. Só os LUTs Rec.709 da pilha valem, cada um com a sua intensidade, sobre o código sRGB. LUTs de Log e o look ficam de fora, e a tela diz isso.
  - Direto só existe para SDR. DNG, Ultra HDR e Foto Log já são luz de cena; passar por Direto jogaria fora a faixa.
- **Espelhar.**
  - TIFF: entra na orientação TIFF (códigos 2, 4, 5 e 7), e os pixels não mudam.
  - JPEG: entra na matriz de giro.
  - Conta-gotas: desfaz o espelho antes de ler.
- **Zoom.** Pinça de 1× a 8× com arrasto; toque duplo volta ao quadro inteiro. O nó da imagem tem a proporção exata da foto, então o conta-gotas lê o pixel certo.
- **Lote.** Várias fotos abertas juntas viram um lote. "Salvar" põe todas na fila com os mesmos ajustes; o neutro do conta-gotas fica só na foto em que foi lido. Fila em serviço de primeiro plano (D16).
- **"Importar a última foto da Samsung"**: ícone de pasta no topo da aba Fotos. Abre o seletor já em DCIM/Camera (`EXTRA_INITIAL_URI`), como no vídeo.
- **Processamento na CPU, sem GL.**
  - O prompt sugere GL até 16384 px com a CPU como reserva. Escolhi só CPU, em faixas.
  - Motivos:
    - o mesmo código dá a prévia e a exportação, então não há duas implementações para manter iguais;
    - a precisão é float32;
    - o teste prova que faixas de 128 linhas e a imagem inteira dão o mesmo resultado em 4096² (|Δ| máx 9,8e-7 com nitidez e ruído; igual sem filtros) [medido];
    - a memória fica limitada para 200 MP.
  - Custo: exportar 200 MP leva dezenas de segundos. [hipótese; precisa de teste no aparelho]
- **Entrada PQ (HDR10) no Estúdio.**
  - Implementada como curva 6: a EOTF ST 2084 leva a nits, e a cena é nits × 0,18/26. Assim o cinza de referência BT.2408 (26 nits) vira 18% e cai no código Samsung Log 540 [medido no teste JVM].
  - Esse ancoramento é uma escolha. Outros usam 203 nits como branco de referência. [hipótese: decisão de produto, documentada]
- **N2.** Os LUTs das Fotos usam a mesma biblioteca e a mesma pilha do Estúdio (D11). O emulador do CI importa 3 cubos gerados (1D 256, 33³ e 65³), empilha os três e mede a composição da prévia.

**Testes** [testado no CI, JVM]
- cinza do pseudo-Log em 540±1;
- rampa igual a `ColorMath`;
- recuperação de realces monotônica e sem mudar a matiz;
- reconstrução do Ultra HDR (fórmula e mapa sintético 2×1);
- entrada TIFF RGB;
- Direto sem LUTs devolve a foto original;
- ida e volta Log → linear → Log, e cinza da Base;
- códigos de orientação com espelho;
- faixas iguais à imagem inteira em 4096².

**No emulador do CI:**
- DNG e JPEG sintéticos passam por exportação e aparecem na Galeria;
- JPEG em Direto, espelhado, com TIFF sRGB;
- JPEG com mapa de ganho lido como Ultra HDR. O emulador gravou o mapa, e o pico de cena foi 2,21 com o branco SDR em 1 [medido no emulador do CI].
- 3 LUTs importados (1D, 33³, 65³) compostos na prévia em 0,48 s no emulador, em software [medido].

## D21. Entrega pela pré-release `ultimo` (prompt v4 P0, 21/12/2026)

**Problema.** O dono instalou um APK antigo e viu a câmera. Antes, só as tags `v*` geravam uma Release, e quem cria tags é o dono. Os APKs de cada push ficavam soltos como artefatos `0.0.0-ci.N`.

**Decisões**
- **Release contínua.** Um job `ultimo` no CI roda depois de `build` e `emulador`, e só se os dois passarem. Ele roda só em push na branch padrão.
  - Apaga a pré-release `ultimo` e a tag dela, e cria as duas de novo no commit testado.
  - Anexa: `ProjetoCamera-<versão>.apk`, `permissoes.txt`, `assinatura.txt` e `parity-report.md`.
  - Quem cria a tag é o próprio workflow (`contents: write`). O proxy da sessão continua sem criar tags, e nem precisa.
  - Tags criadas pelo `GITHUB_TOKEN` não disparam outro workflow, então não há laço [oficial: documentação do GitHub Actions].
  - As tags `v*` continuam gerando a Release da versão, como antes.
- **Versão legível.**
  - O arquivo `VERSION` guarda o número do marco (2.1.0 no P0, 2.2.0 no P1...).
  - Push comum: `versionName` = `<VERSION>-build.<execução>+<hash curto>`. Tag `v*`: o número puro.
  - `versionCode` = número da execução + 100, sempre crescente.
  - No nome do arquivo do APK e do artefato, o `+` vira `-`, para o GitHub não trocar o caractere.
  - Build local: `<VERSION>-local+<hash>`, com hash e branch lidos do git.
  - Hash, branch e data do build entram no `BuildConfig` e aparecem em Mais > Sobre e no Diagnóstico.
- **Notas em português simples.** As mensagens de commit seguem em inglês (regra do dono). Para as notas da `ultimo`:
  - cada commit pode trazer uma linha `Resumo: <frase em pt-BR>`, e as notas usam essa linha;
  - sem ela, o tipo é traduzido (feat = Novidade, fix = Correção...) e o assunto fica em inglês.
- **Sem checagem de atualização pelo app.** O app não tem `INTERNET`, então não pode saber sozinho que há versão nova. Mais > Sobre, o tutorial e o README mostram os 4 passos e o link como texto copiável.
- **Guarda contra a câmera.** `.github/scripts/manifest_guard.py` lê o `aapt2 dump xmltree` do manifesto e quebra o build em três casos:
  - `RECORD_AUDIO`;
  - serviço com tipo câmera (0x40) ou microfone (0x80);
  - activity própria com ação de câmera.
  
  A ação `VIDEO_CAMERA` dentro de `<queries>` é permitida: é ela que acha o app da Samsung. Testei o script nos dois sentidos, com o manifesto real e com um manifesto adulterado. Um teste do emulador confere que a barra tem exatamente Estúdio, Fotos, Galeria e Mais.
- **PR por marco.** O prompt v4 pede um PR por marco, mas a branch padrão do repositório é a própria branch da sessão (D13): não há para onde abrir PR. Cada marco é uma série de commits nessa branch, e a `ultimo` cumpre o papel de entrega. Se o dono criar uma `main`, os PRs passam a ser possíveis.

## D22. Desempenho: R8, Baseline Profile, Compose, memória, StrictMode e fila persistente (prompt v4 P1, 21/12/2026)

**Decisões**
- **R8.**
  - O modo completo já é o padrão do AGP 9, e nenhum arquivo tem `-dontoptimize` nem `-keep class **`.
  - As regras próprias passaram a valer só para as classes `@Serializable` do app (formato `-if`, igual às regras oficiais do kotlinx.serialization).
  - APK: 5.097.153 para 5.080.765 bytes só com as regras [medido localmente; o CI mostra o tamanho em cada build].
  - Com o código novo do P1, o APK subiu para 5.115.405 bytes. Para ficar abaixo do anterior:
    - saíram do pacote os metadados do Kotlin (`kotlin/**`, sem kotlin-reflect), `DebugProbesKt.bin` e as cópias de `LICENSE.txt` das bibliotecas AndroidX (as licenças estão em `assets/licencas` e em Mais > Sobre);
    - a fonte Inter virou um subconjunto latino (ASCII, Latin-1, pontuação, setas e símbolos usados), de 876 KB para 237 KB, com os eixos `wght` e `opsz` preservados. Um script conferiu que todo caractere dos textos de UI está no subconjunto. A OFL 1.1 permite o subconjunto, e a Inter não tem nome reservado.
  - Resultado: **4.730.413 bytes** [medido localmente].
- **Baseline Profile + Startup Profile.**
  - Módulo `baselineprofile` (`com.android.test`, `androidx.baselineprofile` 1.5.0, `benchmark-macro-junit4` 1.5.0, Apache-2.0) e `profileinstaller` 1.4.1 no app.
  - Jornadas: abrir o app, as 4 abas, vídeo sintético no Estúdio com sliders, foto sintética de 12 MP com sliders, e rolagem da Galeria. A UiAutomator acha as abas pelos test tags (`testTagsAsResourceId`).
  - A geração roda no workflow `perfil.yml` (manual e semanal), num emulador API 35, com até 3 tentativas registradas em `perfil-tentativas.txt`. O próprio workflow faz commit do perfil na branch. Não há PR porque não existe outra branch de base (D13, D21).
  - Se o push for recusado, o perfil fica no artefato `baseline-profile`. No PC do dono, a alternativa é `./gradlew :app:generateBaselineProfile` com um aparelho ligado.
  - O manifesto ganhou `<profileable android:shell="true">`, que o Macrobenchmark exige em builds de release. Só o `adb` do próprio dono usa isso; não abre nada para outros apps.
- **Macrobenchmark.**
  - `StartupTimingMetric` (partida fria sem compilação e com o perfil) e `FrameTimingMetric` (rolagem da Galeria), no mesmo workflow, como informação (`continue-on-error`).
  - Os números do emulador não representam o S25 Ultra: GPU por software, CPU x86. Servem para comparar commits entre si.
  - Meta no aparelho: partida fria abaixo de 1,5 s [precisa de teste no aparelho]. O app mede a partida a frio no próprio aparelho, do início do processo ao primeiro quadro, e o Diagnóstico mostra a última e a mediana.
- **Compose.**
  - Um só arquivo `compose-stability.conf` para todos os módulos. Ele declara estáveis os modelos de `core-color` e `core-image` (módulos JVM, sem `@Immutable`), as listas, `Uri`, `ImageBitmap`, os ViewModels, `RoundedPolygon`, `ScopeData`, `App` e `MainActivity`.
  - `StudioUi`, `DevelopUi` e `GalleryUi` ganharam `@Immutable`: são sempre trocados por `copy()`, nunca mutados.
  - Com strong skipping, um parâmetro instável é comparado por identidade. Um estado refeito a cada tique recompunha o painel inteiro.
  - O CI roda o relatório do compilador (`-PcomposeReports=true`). `compose_guard.py` quebra o build se uma função de tela principal receber parâmetro instável, fora de uma lista curta e justificada: `AnimatedVisibilityScope`, `NavHostController` e o `FloatArray` do quadro de prévia dos LUTs. O relatório vai para o artefato do build (`out/compose`).
  - **Estado de alto tráfego:**
    - a posição do vídeo, o fps da prévia e os escopos ganharam composables próprios, que coletam o fluxo sozinhos (só eles recompõem);
    - o fps saiu de `StudioUi` para um fluxo separado;
    - o zoom e o arrasto das Fotos já eram lidos dentro de `graphicsLayer { }`.
  - Listas lazy: todo item tem `key` estável e `contentType`. As filas são `Column` com `key(id)`.
  - `collectAsState` está proibido por uma busca no CI; hoje há zero usos.
- **Memória.**
  - O TIFF (RGB e Foto Log) passou a ser lido por faixas direto do arquivo (`TiffReader.readRows`). Antes, o arquivo inteiro ia para a memória: 600 MB num TIFF de 100 MP.
  - `largeHeap` foi removido. O teste do emulador `MemoryTest` gera um TIFF de 100 MP e exporta Foto Log TIFF 16 e JPEG P3 por faixas. Ele confere que o app roda sem `largeHeap`, mede o pico de heap Java e nativo e imprime `memoryClass` no log [medido no emulador do CI; o número fica no log do job e em STATUS].
  - O cache de miniaturas da Galeria passou de 64 MB fixos para 1/8 da `memoryClass`.
  - `onTrimMemory` chama `MemoryPressure`:
    - fundo: corta as miniaturas da Galeria pela metade;
    - falta de memória: esvazia as miniaturas, os previews de LUT e os cubos já lidos, e solta as imagens de comparação das Fotos que não estão na tela (são refeitas quando voltam).
- **StrictMode.**
  - Em debug: `detectAll` + `penaltyLog` nas duas políticas.
  - Nos testes do emulador, em vez de `penaltyDeath`, um `penaltyListener` guarda as violações. O teste de navegação falha se houver leitura ou escrita de disco, ou rede, na thread principal com o código do app na pilha, e mostra onde. Fica mais legível que um processo derrubado.
  - **Correções:**
    - `JsonStore` e `ErrorLog` gravam numa thread própria (`Io.writer`, com escritas coalescidas);
    - as preferências e os índices são lidos fora da thread principal no início do processo;
    - a `MainActivity` segura a splash até isso terminar;
    - a Sondagem do Início e o relatório de falha são lidos em IO.
- **Fila que sobrevive ao processo.**
  - As filas de vídeo e de foto guardam em `filesDir/fila.json` (com versão) os itens que estão esperando ou em andamento. A gravação só acontece quando esse conjunto muda, nunca a cada progresso.
  - Se o app abrir com itens salvos e as filas vazias, aparece "Retomar N itens?", com Retomar e Descartar. Os itens voltam como esperando.
  - Teste real de morte do processo: `queue_kill_test.sh` roda a fase 1 (enfileira 2 fotos de 40 MP e espera a primeira começar), dá `am force-stop` e roda a fase 2 (vê o diálogo, toca em Retomar e confere os 2 itens). O vídeo usa o mesmo caminho, mas não tem teste de morte próprio.
  - `onTimeout` e a pausa térmica já existiam (D9, D17).
  - Limite [hipótese]: um vídeo aberto pelo seletor de documentos pode perder a permissão depois que o processo morre. Se a leitura falhar, o item é descartado e registrado no Diagnóstico.

## D23. Editor de Fotos: prévia em GL, histórico e fluxo de trabalho (prompt v4 P2, 21/12/2026)

**Decisões**
- **Prévia em GL com proxy.**
  - O proxy é a própria cena da prévia, com no máximo 2048 px no lado maior. É gerado uma vez por foto, em faixas, e de novo quando muda algo que só a CPU faz: balanço do DNG, nitidez, ruído, recuperação de realces, modo ou recorte.
  - Ele vai em Samsung Log para uma textura RGBA32F (`NEAREST`, desenhada 1:1). O `OffscreenLook` (core-gl) o desenha num FBO, numa thread GL própria, com o mesmo `LookShader` do Estúdio e o LUT empilhado 33³.
  - A exposição é o `uExposure` do shader: o slider não espera a CPU. Look, intensidade, ajustes e pilha só refazem o LUT 33³.
  - A leitura volta para o `Image` de sempre (`glReadPixels`, com uma tabela que converte o código de tela em sRGB como `LookApplier.toSpace`). Assim o zoom, o antes/depois e o conta-gotas seguem iguais.
  - A CPU continua sendo a fonte da verdade (D20): 250 ms depois do último movimento, a prévia fina da CPU substitui o quadro do GL, já com nitidez e redução de ruído. Enquanto isso aparece o selo "Refinando".
  - O modo Direto não tem estágio Log e fica só na CPU. Se o GL falhar ao criar o contexto, tudo volta à CPU como antes.
  - Teste de paridade no emulador (GLES por software): 3 imagens sintéticas, gama 2,2 e 2,4, ΔE Oklab×100 médio < 0,3 [testado no emulador do CI; os números ficam no log].
- **Zoom com detalhe.**
  - Com zoom de 1,5× ou mais, parado por 400 ms, a área visível é renderizada na CPU com até 2048 px, chegando a 100% quando o recorte é pequeno, e posta sobre o proxy.
  - DNG: recorte do revelador, com origem par para manter o Bayer. JPEG/HEIC: `decodeRegion`. TIFF: só as faixas e colunas da área.
  - Qualquer ajuste descarta o detalhe, que volta quando o zoom para de novo.
- **Desfazer e refazer.**
  - `EditHistory` (core-ui, genérico, também para o Estúdio no P3) guarda parâmetros, nunca pixels, com no máximo 100 passos.
  - Um passo nasce quando os controles ficam parados por 0,5 s. Um gesto de slider vira um passo, e o mesmo vale para look, LUT, recorte, espelho e modo. Isso evita espalhar `onValueChangeFinished` por todos os controles, mas o `LabeledSlider` agora o expõe para quem precisar.
  - Os nomes vêm de `EditLabels` ("Exposição +0,3 EV", "Look CORINGA 70%"; vários de uma vez = "N ajustes").
  - Toque longo em Desfazer abre o histórico, e tocar num passo pula para ele.
  - O histórico vive no ViewModel, então sobrevive à rotação. Abrir outra foto o zera; no lote, cada foto tem o seu.
  - Ele não sobrevive à morte do processo [decisão: as saídas ficam em `fila.json`, o histórico não].
  - As saídas (JPEG, TIFF, predefinição) não entram no histórico: são escolhas de entrega, não edição.
- **Indicador e reset.**
  - Um ponto aparece na aba que tem algo fora do padrão. Cada slider alterado mostra um ícone de zerar (o toque duplo continua valendo).
  - "Zerar tudo" fica no menu e pode ser desfeito por 8 s pela snackbar.
- **Copiar e colar.**
  - Os grupos são: exposição, balanço, look, pilha, ajustes, detalhe, modo e geometria. Já vêm marcados look, pilha, ajustes e exposição.
  - A área de cópia vale para o processo inteiro.
  - "Sincronizar com o lote" aplica tudo menos o balanço de branco de cada foto. No lote, cada foto agora guarda os seus ajustes, e a exportação usa os de cada uma.
- **Gestos.**
  - Segurar a foto por 250 ms mostra o original (SDR) ou o Log (DNG/Ultra HDR).
  - Toque duplo alterna entre ajustar ao quadro e 100% no ponto tocado.
  - Arrastar a alça do painel para baixo recolhe o painel. Recolhido, sobre a foto fica só o slider principal da última aba usada (exposição, intensidade ou saturação). Arrastar para cima reabre.
  - Os gestos também existem como ações de acessibilidade.
- **Predefinições de exportação.**
  - Mestre (TIFF 16 Log + cópia do DNG), Compartilhar (JPEG P3, lado maior 2560), Ultra HDR cheio e Redes (JPEG 1080×1350, recorte central e qualidade 92), mais as do dono, em `predefinicoes_fotos.json`.
  - Opções: lado maior, tamanho exato, qualidade do JPEG e marca d'água de texto (canto inferior direito, 2,8% do lado menor).
  - O mapa de ganho do Ultra HDR acompanha o recorte e a escala.
  - Os TIFF ficam sempre em resolução total.
  - **Localização:** o app nunca grava GPS (o `Bitmap.compress` não escreve EXIF, e os TIFF só têm as tags do app). A cópia do DNG perde o bloco GPS por padrão (`TiffEdit.stripGps`), que zera as entradas e as coordenadas fora delas.
- **Escopos e leitura.**
  - As Fotos usam o mesmo `ScopeData`/`ScopesView` do Estúdio: histograma em stops, forma de onda e recorte do sinal. O cálculo é na CPU, a cada prévia fina.
  - Recorte de realces e sombras, opcional: vermelho onde um canal chega a 254 e azul onde os três ficam em 1 ou menos.
  - O conta-gotas de cinza lê o Log em porcentagem (média de 3×3), para qualquer entrada.

## D24. Estúdio: corte, look por clipe, predefinições e notificação (prompt v4 P3, 21/12/2026)

**Decisões**
- **Corte.**
  - O `Transcoder` busca o quadro-chave anterior ao início (`SEEK_TO_PREVIOUS_SYNC`) e descarta o que vem antes. Ao passar do fim, fecha o codificador.
  - O tempo zero da saída é o primeiro quadro exportado, e o áudio usa a mesma origem: as amostras antes dela caem, e as do fim em diante param.
  - Com fps fixo, o número de quadros é `ceil(duração × fps)`.
  - A matemática está em `TrimMath` (JVM): limites, mínimo de 0,1 s, carimbos, quadros e tamanho estimado (vídeo + AAC de cerca de 256 kbit/s).
  - Tela: duas alças (`RangeSlider`) sobre 8 quadros do clipe (`MediaMetadataRetriever`, em IO), mais a duração final e o tamanho estimado.
- **Look por clipe.**
  - Cada clipe guarda o seu `ClipEdit`: look, intensidade, ajustes, exposição, pilha e corte. Trocar de clipe guarda o atual e restaura o outro. A exportação usa o de cada um (`StudioExport.settingsFor`, testado na JVM).
  - "Aplicar a todos" copia o look, não o corte. "Copiar do anterior" traz o look do clipe anterior.
  - A fila mostra o look de cada item.
- **Predefinições.**
  - Mestre 10 bits (HEVC, 200 Mbit/s, só quadros-chave), Compartilhar 4K30 (60 Mbit/s, lado maior 3840) e Leve 1080p (16 Mbit/s, 8 bits), mais as do dono, em `predefinicoes_video.json`. Elas mexem só nas opções de exportação, nunca no look.
  - Também dá para escolher o tamanho máximo.
- **Pasta e nome.**
  - A pasta é escolhida pelo seletor do sistema (SAF, permissão persistente). Se a gravação na pasta falhar, o vídeo vai para Filmes/ProjetoCamera, com aviso.
  - O nome segue `{nome}_{look}_{data}` (`NamePattern`, JVM), com caracteres fora de `[A-Za-z0-9._-]` trocados por `_`.
  - Limite: um vídeo gravado fora do MediaStore não aparece na Galeria do app, e a tela diz isso.
- **Notificação.**
  - Com um vídeo: Abrir, Compartilhar e Ver na Galeria. Com um lote: resumo com nome e look de cada item.
  - O progresso mostra o tempo restante, calculado pela velocidade até ali.
  - A pausa térmica diz o motivo (grave, crítico ou emergência, como o sistema informa).
  - "Ver na Galeria" abre o app direto na aba Galeria (`Incoming.EXTRA_TAB`).
- **Comparador de looks.** O quadro atual é capturado pelo GL (480×270), cada look é renderizado na CPU com LUT 33³, e os looks aparecem em 2 ou 4 painéis. Tocar num painel escolhe aquele look.
- **Entrada.**
  - A aba Exportar avisa antes de exportar sobre:
    - áudio que não cabe em MP4 sem recodificar;
    - quadros variáveis (VFR);
    - rotação;
    - PQ.
  - O que a exportação mudou ou não conseguiu manter (avisos do `Transcoder`) fica no índice da Galeria e aparece como cartão nas Informações do vídeo, junto com o corte.
- **Desfazer e refazer** no Estúdio: o mesmo `EditHistory` do P2, por clipe, sobre o look (um passo quando os controles ficam parados por 0,5 s). Toque longo em Desfazer abre o histórico.

## D25. Layout e experiência (prompt v4 P4, 21/12/2026)

**Decisões**
- **Um destaque por tela.**
  - O destaque é marcado com `Modifier.primaryAction()` (uma propriedade de semântica). O teste do emulador conta quantos há em cada tela principal.
  - Início: o cartão "Continuar de onde parou". Telas vazias: o botão de importar. Os outros botões são tonais ou de contorno.
- **Contraste AA.** `ContrastTest` (JVM) confere 11 pares de texto (≥ 4,5:1) e o contorno (≥ 3:1) nas 5 cores de destaque, claro e escuro. Todos passam [testado no CI].
- **Personalizar** (Mais):
  - tema do sistema, claro ou escuro, para Início, Galeria e Mais;
  - cor de destaque: Âmbar (padrão), Azul, Verde, Rosa ou Violeta;
  - vibração desligada, leve ou normal;
  - grade da Galeria pequena, média ou grande (88, 112 ou 148 dp).
  
  Estúdio e Fotos seguem sempre escuros, sem cor dinâmica, e a prévia é preto puro. O idioma é só pt-BR.
- **Painéis de edição de 3 alturas** (`EditPanel`):
  - recolhido mostra só o controle ativo sobre a imagem; médio cerca de 48%; aberto deixa a prévia à vista;
  - arrastar a alça muda um nível, tocar alterna entre recolhido e médio;
  - em paisagem e telas largas, o painel continua lateral.
- **Fileira de ferramentas** (`ToolStrip`):
  - acaba a rolagem longa de sliders: os controles ficam em chips (com o valor quando alterado) e um único slider grande de precisão vale para o escolhido;
  - Fotos: Luz, Cor, Detalhe, Look (com LUTs), Recorte e Saída. Estúdio: a aba Ajustes.
- **Movimento.**
  - Folhas e painéis com mola. Formas que mudam continuam onde já existiam (cartões, distintivos, botões do Monitor). Indicadores ondulados nas filas.
  - A transição compartilhada miniatura → detalhe da Galeria já existia (D15).
  - Com "remover animações" no sistema (`ANIMATOR_DURATION_SCALE` = 0), a troca de abas é instantânea, o painel não anima e o esquema de movimento passa de expressivo a padrão.
  - A vibração passa por `Feel.tick`, que respeita o nível escolhido.
- **Início.**
  - "Continuar de onde parou" mostra o último vídeo ou foto aberto, com miniatura e look (`LastProject`, gravado pelo Estúdio e pelas Fotos).
  - Acesso rápido a "Gravar em Samsung Log" e "Importar o último da Samsung"; o arquivo importado vai sozinho para o Estúdio ou para Fotos.
  - Faixa com os últimos 6 itens da Galeria.
- **Ajuda no contexto.**
  - Um botão "?" em Início, Estúdio, Fotos, Galeria, Mais e Diagnóstico, com uma frase.
  - Os estados vazios ganharam desenhos de traço feitos para o app: filme, foto, grade e cubo.
- **Acessibilidade.**
  - Os sliders dizem "Exposição, mais 0,30 EV" (`spoken`, teste JVM).
  - Os gestos têm ações de acessibilidade: segurar ou dividir a prévia, mudar a altura do painel, histórico.
  - Os alvos abaixo de 48 dp foram corrigidos: o ícone de zerar e o "x" dos clipes.
  - O teste do emulador confere rótulo e 48 dp em todo elemento tocável das 5 telas principais.
  - Fonte a 200%: um teste confere que as abas e os títulos não cortam, e tira capturas.

## D26. Robustez, testes e segurança (prompt v4 P5, 21/12/2026)

**Decisões**
- **Fuzz** (JVM, semente fixa, 10 000 casos cada):
  - parser `.cube`;
  - importador de presets;
  - leitor TIFF;
  - leitor DNG;
  - decodificador LJ92.
  
  A entrada é aleatória, mutada, truncada ou com tamanhos gigantes.
  - O fuzz achou falhas reais nos leitores de imagem: estouro de inteiro, buffer de tamanho negativo, índice fora do vetor, falta de memória num LJ92 com cabeçalho mentiroso, e erro de Deflate escapando como `DataFormatException`.
  - Correção: posições e tamanhos são validados antes de alocar (`MAX_SAMPLES` = 600 M amostras; um LJ92 não pode prometer mais amostras do que bits de dados). Qualquer outra falha de arquivo corrompido vira `TiffFormatException` com mensagem (`guarded`).
  - O parser `.cube` e o importador de presets já resistiam.
  - Tempo: TIFF 2,2 s, DNG 2,0 s, LJ92 0,1 s [medido].
- **Cancelamento** (emulador): cancelar no meio uma exportação de vídeo e uma de foto não deixa arquivo parcial no MediaStore (nem pendente). Uma nova exportação logo depois funciona, o que mostra que o codificador, o EGL e as `Surface` foram soltos no `finally`.
- **Lint rigoroso.** `warningsAsErrors = true` no app (que confere todos os módulos).
  - Desligados com justificativa no `build.gradle.kts`:
    - versões (D10/D22, o Dependabot cuida);
    - `UseKtx` (estilo);
    - `ExifInterface` (minSdk 34);
    - `ChromeOsAbiSupport` (só arm64).
  - Corrigido:
    - 25 textos sem uso;
    - plurais (com a forma "many" do português);
    - `tools:locale="pt"` para o corretor;
    - `Context` em campo estático (a fila guarda só um sinal de cancelamento);
    - estado com `mutableIntStateOf`.
- **Manifesto.**
  - `dataExtractionRules` exclui tudo de backup e transferência, além do `allowBackup=false`.
  - `manifest_guard.py` também falha se houver:
    - componente exportado fora da activity principal e do receptor do profileinstaller (protegido por `DUMP`);
    - tráfego sem TLS;
    - backup ligado;
    - `<queries>` além do app da Samsung e das ações de câmera.
- **CI.**
  - `dependabot.yml` (Gradle e Actions, semanal, agrupado).
  - As Actions estão fixadas na versão principal (`@v4`, `@v2`). Os hashes exatos não puderam ser conferidos daqui (a sessão só lê este repositório), e o Dependabot propõe as atualizações.
  - Cache do Gradle pelo `setup-gradle`. Tempo do CI: cerca de 9 a 13 min, com os jobs em paralelo [medido nos runs].
  - Passo de licenças: a árvore de dependências do APK de release é comparada com `componentes.json`, que agora diz os grupos Maven de cada entrada. Falta de entrada ou licença fora de Apache/MIT/BSD/OFL quebra o build.
- **Diagnóstico.** O relatório traz:
  - build, hash e branch;
  - classe de memória e heap;
  - estado térmico;
  - espaço livre;
  - caminho da prévia das Fotos (GL ou CPU, com o motivo);
  - tempos e números da última exportação de vídeo e de foto;
  - as últimas 20 linhas do registro, com nomes de arquivo, caminhos e URIs trocados por marcadores (`Redact`, teste JVM).
- **Atualização sem perda.**
  - `luts/index.json` e `galeria.json` passam a ser `{"versao":2,"itens":[...]}`. A versão 1 (lista solta, até a v2.5.0) e versões mais novas continuam legíveis (`VersionedJson`, testes JVM, inclusive uma biblioteca no formato da v2.5.0). `fila.json` já tinha versão.
  - Teste real no CI (`atualizacao_test.sh`):
    1. instala o APK do commit anterior e deixa preferências, LUT, índice da Galeria e fila nos formatos antigos;
    2. instala o novo por cima;
    3. `UpdateTest` confere que nada se perdeu e que o índice é regravado no formato novo.
- **Tags do prompt v4.** Só recebem tag commits com o CI todo verde: v2.1.0 (ca2e0d2), v2.2.0 (febafff) e v2.6.0 (c937ec6). De v2.3.0 a v2.5.0 o job do emulador ficou vermelho no commit do marco (teste novo ajustado no commit seguinte); o conteúdo deles está na v2.6.0. Motivo: uma tag gera uma Release, e uma Release não deve apontar para um commit que o CI reprovou.

## Matriz de viabilidade (fim da Fase 0)

Legenda: **P** = público/documentado; **L** = limitado ou dependente do aparelho (a Sondagem decide); **I** = impossível para terceiros sem engenharia reversa. Esforço e ganho de 1 (baixo) a 3 (alto).

| Recurso | Viab. | Esforço | Ganho | Marco | Observação |
|---|:-:|:-:|:-:|:-:|---|
| Motor de cor Kotlin + LUT 33/65 | P | 2 | 3 | M1 | feito, paridade medida |
| Sondagem completa + auto-teste | P | 2 | 3 | M1 | |
| Importar vídeo Samsung Log + look em tempo real | P | 2 | 3 | M2 | |
| Exportar HEVC 10-bit Rec.709 | L | 2 | 3 | M2 | Main10 por Surface: testar no aparelho |
| fps constante, lote, segundo plano, térmica | P | 2 | 2 | M2 | |
| Gravar Samsung Log no nosso app | **I** | (não se aplica) | (não se aplica) | (não se aplica) | ramo B: abre o app Samsung |
| Câmera: HLG10 10-bit | L | 3 | 3 | M3 | depende do perfil anunciado |
| Câmera: ISO/shutter/WB/foco manuais | L | 2 | 3 | M3 | `MANUAL_SENSOR` costuma vir |
| Zebra, false color, histograma, forma de onda | P | 2 | 3 | M3 | calibrados na curva do fluxo gravado |
| Lentes ultra/3×/5× | L | 1 | 2 | M3 | IDs físicos da câmera lógica |
| Open Gate / 4:3 em vídeo | L | 1 | 2 | M3 | se houver tamanho 4:3 no encoder |
| 8K / 4K120 em app de terceiros | L | 1 | 2 | M3 | relatos de limite ~4K; Sondagem testa |
| Foto RAW/DNG | L | 2 | 3 | M4 | RAW_SENSOR na resolução liberada |
| 50/200 MP em terceiros | L/I | 1 | 1 | M4 | `MAXIMUM_RESOLUTION` se anunciado |
| Revelar DNG da Samsung (Expert RAW/200 MP) | P | 3 | 3 | M4 | parser DNG próprio (sem compressão + LJ92) |
| Fusão RAW estilo HDR+ | P | 3 | 3 | M4/M5 | porte próprio do artigo |
| Ultra HDR JPEG | P | 1 | 2 | M4 | API Gainmap (Android 14) |
| JPEG Display P3 + ICC | P | 1 | 2 | M4 | `ColorSpace.DISPLAY_P3` + `Bitmap.compress` |
| Noite/astro, bracketing, foco empilhado | P | 3 | 2 | M5 | |
| Tone mapping local + máscara pele/céu | P | 3 | 3 | M5 | sem MediaPipe na 1ª versão |
| Áudio USB, medidores, limitador | P | 2 | 2 | M5 | |
| Gravação em SSD USB-C | L | 2 | 1 | M5 | via SAF/MediaStore em volume externo |
| Gyroflow (.gcsv) | P | 2 | 2 | M6 | formato GCSV documentado [oficial: docs.gyroflow.xyz] |
| Editor de preset, .cube import/export, Apple Log | P | 2 | 2 | M6 | Apple Log já está no motor |
| Saída HDR (HLG/PQ) | L | 2 | 1 | M6 | |

**Roadmap:** M1 (motor + Sondagem + CI) → M2 (Estúdio, maior ganho e garantido) → M3 (Câmera HLG10 + monitoramento) → M4 (Foto) → M5/M6.

**Estado da matriz em 20/12/2026 (fim do prompt v2):**
- **Feito, provado no CI ou no emulador:**
  - motor e LUTs;
  - Sondagem (código);
  - importar e exportar no Estúdio (exportação no emulador pelo caminho H.264);
  - `.cube` importar e exportar, com pilha;
  - parser DNG próprio (sem compressão, Deflate, LJ92);
  - fusão RAW;
  - JPEG Display P3;
  - Ultra HDR (arquivo gerado).
- **Feito, depende do aparelho:**
  - HEVC 10 bits;
  - câmera HLG10;
  - controles manuais;
  - zebra, falsa cor e escopos ao vivo;
  - lentes;
  - 4:3 (se o tamanho existir);
  - Foto RAW pelo `DngCreator`;
  - resolução máxima (só se anunciada);
  - Retrato e Noite (fusão com look próprio);
  - Auto-ETTR;
  - medidores de áudio.
- **Fora do prompt v2:**
  - bracketing e foco empilhado;
  - tone mapping local com máscara;
  - áudio USB e limitador;
  - gravação em SSD;
  - Gyroflow;
  - editor de preset completo (os "Meus looks" cobrem salvar, compartilhar e importar);
  - saída HDR PQ (a entrada PQ entrou no v3, D20).
- **Impossível:** gravar Samsung Log no nosso app (continua o ramo B).

---

## Fontes

- Samsung Developer, "Samsung Log Video": https://developer.samsung.com/mobile/samsung-log-video.html (lida em 20/12/2026)
- Samsung CamCyclopedia, "Samsung Galaxy Camera Ecosystem": https://r2.community.samsung.com/t5/CamCyclopedia/Samsung-Galaxy-Camera-Ecosystem/ba-p/13958899
- Samsung Community, apps de terceiros no S25: https://us.community.samsung.com/t5/Galaxy-S25/Main-camera-doesn-t-work-with-3rd-party-apps/m-p/3127038
- Digital Camera World, binagem 16-em-1: https://www.digitalcameraworld.com/tech/phones/could-the-galaxy-s26-ultra-be-getting-a-new-improved-24mp-capture-option
- Android Authority, Expert RAW 24 MP: https://androidauthority.com/samsung-expert-raw-24mp-camera-app-3527620
- AOSP, 10-bit camera output: https://source.android.com/docs/core/camera/10-bit-camera-output
- AndroidX Media3, `SingleColorLut.java` (branch release): https://github.com/androidx/media/blob/release/libraries/effect/src/main/java/androidx/media3/effect/SingleColorLut.java
- Android, LUT/HDR em Media3: https://developer.android.com/media/grow/hdr-lut
- Open Camera (licença GPL, versão): https://opencamera.org.uk/ e https://f-droid.org (net.sourceforge.opencamera)
- AGP release notes: https://developer.android.com/build/releases/agp-9-5-0-release-notes
- libultrahdr: https://github.com/google/libultrahdr (LICENSE)
- hdrplus-python (AGPL): https://github.com/amonod/hdrplus-python (LICENSE)
- hdr-plus-pytorch (MIT): https://github.com/martin-marek/hdr-plus-pytorch (LICENSE)
- Hasinoff et al. 2016, HDR+: https://hdrplusdata.org/hdrplus.pdf
- Monod et al. 2021, IPOL: https://www.ipol.im/pub/art/2021/336/
- Gyroflow GCSV: https://docs.gyroflow.xyz/app/technical-details/gcsv-format
- ITU-R BT.2100 (HLG) e BT.2408 (níveis de referência)
- Relatório de partida: `referencia/Relatorio_S25U_Look_iPhone.md` (seções 2, 11 e 13)
