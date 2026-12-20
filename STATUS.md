# STATUS

*Atualizado: 20/12/2026, marco N4 (v0.6.0) do prompt v2.*

Legenda: **[testado no CI]** passou em teste automatizado na JVM · **[testado no emulador do CI]** passou em teste instrumentado · **[precisa de teste no aparelho]** compila, lógica pronta, nunca rodou num S25U · **[não implementado]**.

## Feito

### Antes do prompt v2
- **M1 (v0.1.0):** motor de cor em Kotlin com paridade medida contra o Python **[testado no CI]**, pipeline GL **[precisa de teste no aparelho]**, Sondagem **[precisa de teste no aparelho]**, CI com lista fechada de permissões **[testado no CI]**.
- **M2 (v0.2.0):** Estúdio com exportação HEVC 10 bits, fila e `.cube` **[precisa de teste no aparelho]**.

### N1. Fundação de UI (v0.3.0)
- Build migrado para AGP 9.5.3, Gradle 9.9.4, compileSdk 37.2, Material 3 1.5.0 Expressive (D10) **[testado no CI]**.
- Módulo `core-ui` com tema expressivo, componentes, ícones e fonte Inter **[precisa de teste no aparelho]**. `JsonStore` **[testado no CI]**.
- Navegação tipada:
  - barra inferior Estúdio, Foto, Câmera, Galeria e Mais;
  - trilho lateral em tela larga;
  - Início viva com o resumo da Sondagem e o último arquivo do app.
  
  **[precisa de teste no aparelho]**
- Primeira execução com tela de Sondagem e barra de progresso **[precisa de teste no aparelho]**.
- Tratador de falhas local, oferta de compartilhar na abertura seguinte e Mais > Diagnóstico **[precisa de teste no aparelho]**.
- Estúdio em `ViewModel` + painéis **[precisa de teste no aparelho]**:
  - preview fixo e folha com abas;
  - miniaturas reais dos looks;
  - antes/depois por divisória e toque longo;
  - fila em folha própria;
  - estado que sobrevive à rotação.
- Lembra look, ajustes e opções de exportação entre aberturas **[testado no CI]** (serialização), restauração **[precisa de teste no aparelho]**.
- Miniaturas: conta de cor das miniaturas igual à do shader **[testado no CI]**.
- Arquivos recebidos de outros apps (Compartilhar / Abrir com) vão para a tela certa **[precisa de teste no aparelho]**.
- Ícone adaptativo próprio e tela de abertura **[precisa de teste no aparelho]**.

### N2. Biblioteca de LUTs (v0.4.0)
- Parser `.cube` robusto **[testado no CI]**:
  - aceita 1D, 3D e 1D+3D, domínios e `INPUT_RANGE`;
  - recusa vírgula decimal com erro claro;
  - limites de 96 MB e 20 s;
  - erros com linha e motivo.
- Biblioteca em `filesDir/luts` **[testado no CI]**:
  - índice JSON e SHA-256 contra duplicatas;
  - `.zip` com defesa contra zip-slip e limites;
  - lixeira com desfazer;
  - os 15 LUTs do pack como "Incluídos".
- Importar por seletor, Compartilhar ou Abrir com **[precisa de teste no aparelho]**.
- Pilha de até 3 LUTs com intensidade própria e espaço de entrada **[testado no CI]**:
  - Samsung Log, Apple Log ou HLG para saída;
  - Rec.709 criativo.
- A pilha vale na prévia, na exportação de vídeo e no `.cube` exportado **[precisa de teste no aparelho]** (composição **[testado no CI]**).
- Tela da biblioteca (Mais > Biblioteca de LUTs e aba LUTs do Estúdio) **[precisa de teste no aparelho]**:
  - miniaturas;
  - renomear, favoritar, trocar a entrada, intensidade padrão;
  - compartilhar, excluir com desfazer de 8 s;
  - reordenar a pilha arrastando.
- "Salvar como meu look" e exportar/importar `.projetocamera.json` **[testado no CI]** (serialização), UI **[precisa de teste no aparelho]**.
- Medido: a prévia 33³ com LUT de terceiros é composta em 60 a 70 ms na JVM do contêiner. A diferença 33³ × 65³ do próprio look é ΔE 0,09, acima da meta de 0,05 do prompt; explicado em D14.

### N3. Galeria (v0.5.0)
- Índice próprio com metadados + MediaStore das pastas do app. Reindexa arquivos de versões anteriores e descarta órfãos **[testado no CI]**.
- Filtros (Tudo, Vídeos, Fotos, RAW, Log, LUTs, Favoritos), busca por nome ou look, ordenação, agrupamento por dia **[testado no CI]**.
- Grade escalonada com cabeçalho do dia fixo, selos (RAW, LOG, 10 bits, duração, grupo), seleção múltipla com barra flutuante **[precisa de teste no aparelho]**.
- Detalhe **[precisa de teste no aparelho]**:
  - pager; zoom por pinça e duplo toque; vídeo;
  - antes e depois com o original do grupo;
  - informações com histograma.
- Ações do detalhe **[precisa de teste no aparelho]**:
  - Compartilhar, Favoritar, Excluir (confirmação do sistema);
  - Abrir no Estúdio e Revelar de novo, com o look restaurado;
  - Salvar look como preset;
  - Usar este `.cube`.
- Vídeos exportados e `.cube` salvos entram na Galeria com metadados, sem reiniciar **[precisa de teste no aparelho]**.

### N4. Foto Log + RAW (v0.6.0)
- `core-image` (JVM) **[testado no CI]**:
  - TIFF de ida e volta, com miniatura em SubIFD;
  - Lossless JPEG;
  - leitor DNG (sem compressão, Deflate e LJ92 em SubIFD);
  - cor do DNG (cinza, cores, Kelvin, conta-gotas);
  - demosaic (PSNR 47 dB);
  - Foto Log (cinza 18% no código 540);
  - fusão (deslocamento recuperado, ruído ×1,82 com 4 quadros).
- Medido: fusão de 8 × 12,5 MP em 1,2 s na JVM do contêiner **[medido]**; no S25U **[precisa de teste no aparelho]**.
- Revelar **[precisa de teste no aparelho]**:
  - entradas: DNG, JPEG/HEIC/Ultra HDR por faixas, TIFF Log;
  - prévia rápida;
  - controles: exposição, Kelvin, tint, conta-gotas (DNG), nitidez, ruído;
  - look, pilha de LUTs, ajustes, recorte e giro;
  - antes e depois, falsa cor, histograma.
- Saídas da revelação, em fila com notificação e todas na Galeria agrupadas **[precisa de teste no aparelho]**:
  - JPEG Display P3;
  - Ultra HDR;
  - TIFF 16 com look (sRGB, P3 ou 2020);
  - Foto Log TIFF e JPEG;
  - cópia do DNG.
- Câmera da Foto (Camera2) **[precisa de teste no aparelho]**:
  - modos Log + RAW, Máxima qualidade (fusão), Retrato, Noite, Máxima resolução e JPEG, só os que a lente libera;
  - lentes 0,6×, 1×, 3×, 5× (o que o aparelho expuser);
  - modo manual com mostradores de ISO, velocidade, Kelvin, foco e EV;
  - toque para focar, pinça para zoom;
  - grade, nível, cronômetro, falsa cor e zebra, histograma;
  - disparador que muda de forma.
- A Galeria mostra os TIFF de 16 bits pela miniatura embutida **[testado no CI]** (leitura) / **[precisa de teste no aparelho]** (tela).

## Pendente
- **Tela provisória até N5:** a aba Câmera só oferece gravar em Samsung Log pela câmera da Samsung.
- N5 Câmera de vídeo, N6 Acabamento.
- Teste instrumentado da revelação (DNG/JPEG sintético no emulador) (N6).
- Teste instrumentado da Galeria com itens falsos no MediaStore (N6, emulador do CI).
- Pendências antigas que continuam:
  - teste instrumentado do transcodificador (N6, emulador no CI);
  - entrada PQ/HDR10 **[não implementado]**;
  - conferir no S25U: preview 4K ≥ 30 fps, exportação 4K24 ≥ 1× tempo real, rotação em retrato, 10 bits real, etiqueta de cor do Samsung Log.

## Tags a criar pelo dono
O proxy das sessões recusa tags. No PC, dentro do repositório:
```
git fetch origin
git tag v0.2.0 f93c6e7 && git push origin v0.2.0
git tag v0.3.0 a4cda31 && git push origin v0.3.0
git tag v0.4.0 428eef0 && git push origin v0.4.0
git tag v0.5.0 1783b5b && git push origin v0.5.0
git tag v0.6.0 <commit "feat(photo)" no git log> && git push origin v0.6.0
```
(`v0.1.0` já existe.) Cada tag dispara o CI, que cria a Release com o APK assinado. Lembrete: se a chave do CI for renovada (cache expirado), desinstale a versão anterior antes de instalar a nova.

## Próximo passo
N5: Câmera de vídeo (Camera2 manual, HLG10 HEVC 10 bits, monitor com o mesmo LookPipeline, Auto-ETTR, áudio AAC, serviço câmera+microfone).
