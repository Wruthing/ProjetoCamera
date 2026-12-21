# STATUS

*Atualizado: 21/12/2026, prompt v4 concluído (P0 a P5, v2.6.0). O app não captura (D19).*

**APK mais novo:** sempre na pré-release [`ultimo`](https://github.com/Wruthing/ProjetoCamera/releases/tag/ultimo), refeita pelo CI a cada push com todos os testes verdes (D21).

Legenda:
- **[testado no CI]**: passou em teste automatizado na JVM.
- **[testado no emulador do CI]**: passou em teste instrumentado no Android 15 emulado.
- **[precisa de teste no aparelho]**: compila e a lógica está pronta, mas nunca rodou num S25U.
- **[não implementado]**

## Prompt v4 (em andamento)

### P0. Entrega (v2.1.0)
- **Job `ultimo` no CI:** depois de `build` e `emulador`, refaz a pré-release com o APK, as permissões, a assinatura e a paridade **[testado no CI, conferir no log do job `ultimo`]**.
- **Versão:** `2.1.0-build.N+hash`. Hash, branch e data do build aparecem em Mais > Sobre e no Diagnóstico. A tela Sobre é **[testado no emulador do CI]**.
- **"Como instalar a versão mais nova":** em Sobre (com link para copiar), no tutorial (4º cartão) e no README. Aparência **[precisa de teste no aparelho]**.
- **Guarda sem câmera:** `manifest_guard.py` no CI **[testado no CI]**, conferido também com um manifesto adulterado. O emulador confere que a barra tem exatamente 4 abas **[testado no emulador do CI]**.

### P1. Desempenho (v2.2.0)
- **R8:** modo completo e regras só para os modelos `@Serializable`, mais a fonte Inter em subconjunto latino e sem metadados do Kotlin. APK de 5.097.153 (v2.1.0) para 4.730.413 bytes **[medido]**.
- **Baseline + Startup Profile:**
  - módulo `baselineprofile` com as jornadas do prompt e `profileinstaller` **[testado no CI: compila]**;
  - geração no emulador pelo workflow `perfil.yml` (manual e semanal) **[precisa rodar o workflow]**: Actions > Perfil e benchmarks > Run workflow;
  - se o push do bot for recusado, o perfil fica no artefato `baseline-profile`.
- **Macrobenchmark** de partida fria e rolagem: informativo, no mesmo workflow. Os números do emulador não valem para o S25U. A partida fria no aparelho aparece no Diagnóstico **[precisa de teste no aparelho]**.
- **Compose:**
  - estabilidade conferida no CI (`compose_guard.py`) **[testado no CI]**;
  - posição, fps e escopos isolados;
  - `key` e `contentType` em todas as listas;
  - zero `collectAsState` (busca no CI).
- **Memória:**
  - TIFF lido por faixas **[testado no CI]**;
  - `largeHeap` removido;
  - exportação de 100 MP sem `largeHeap` **[testado no emulador do CI; números no log do job `emulador`]**;
  - cache da Galeria pela `memoryClass` e `onTrimMemory` **[precisa de teste no aparelho]**.
- **StrictMode em debug:** a volta completa pelas abas falha se houver disco ou rede na thread principal **[testado no emulador do CI]**.
- **Fila persistente:**
  - `fila.json` e "Retomar N itens?";
  - sobrevive a `am force-stop` **[testado no emulador do CI]**.

- **Medido no emulador (P1):**
  - 100 MP exportados sem `largeHeap`: memoryClass 192 MB, pico Java 103 MB, pico nativo 172 MB, 204 s no emulador;
  - Baseline e Startup Profile gerados no emulador na 1ª tentativa, com 24.797 regras, e commitados pelo workflow.

### P2. Editor de Fotos (v2.3.0)
- **Prévia em GL com proxy:**
  - paridade GL/CPU **[testado no emulador do CI]**;
  - o slider de exposição em foto de 24 MP é desenhado pelo GL durante o arraste **[testado no emulador do CI]**;
  - fluidez de 120 Hz **[precisa de teste no aparelho]**.
- **Zoom com detalhe** da área visível na CPU **[precisa de teste no aparelho]**.
- **Desfazer, refazer e histórico:**
  - pilha, limite e serialização **[testado no CI]**;
  - sobrevive à rotação **[testado no emulador do CI]**.
- **Ponto nas abas alteradas, ícone de zerar e "Zerar tudo"** com desfazer por 8 s **[precisa de teste no aparelho]**.
- **Copiar e colar por grupos e sincronizar com o lote:** a lógica é **[testado no CI]**; a tela, **[precisa de teste no aparelho]**.
- **Gestos:**
  - recolher e reabrir o painel **[testado no emulador do CI]**;
  - segurar para ver o original, e toque duplo para ajustar ou 100% **[precisa de teste no aparelho]**.
- **Predefinições de exportação, tamanho, qualidade, marca d'água e DNG sem GPS:** a lógica é **[testado no CI]**; o resultado nos arquivos, **[precisa de teste no aparelho]**.
- **Escopos do Estúdio nas Fotos, recorte de realces e sombras, e conta-gotas de cinza em Log** **[precisa de teste no aparelho]**.

### P3. Estúdio (v2.4.0)
- **Corte de início e fim:**
  - matemática **[testado no CI]**;
  - exportação cortada com duração, quadros e áudio conferidos **[testado no emulador do CI]**;
  - alças e tira de quadros na tela **[precisa de teste no aparelho]**.
- **Look por clipe**, "Aplicar a todos" e "Copiar do anterior":
  - lógica **[testado no CI]**;
  - cada saída com o seu LUT **[testado no emulador do CI]**.
- **Predefinições, pasta (SAF) e padrão de nome:**
  - lógica **[testado no CI]**;
  - gravação numa pasta escolhida **[precisa de teste no aparelho]**.
- **Notificação** com Abrir, Compartilhar, Ver na Galeria, tempo restante e motivo da pausa térmica **[precisa de teste no aparelho]**.
- **Comparador de looks** de 2 ou 4 painéis **[precisa de teste no aparelho]**.
- **Avisos de entrada** (áudio, VFR, rotação, PQ) e cartão "O que a exportação mudou" na Galeria **[precisa de teste no aparelho]**.
- **Desfazer e refazer no Estúdio:** pilha **[testado no CI]** (P2); a tela, **[precisa de teste no aparelho]**.
- 4K 10 bits real e velocidade **[precisa de teste no aparelho]**.

- **Medido no emulador (P3):**
  - corte de 0,5 s a 1,5 s: 24 quadros, 1015 ms, vídeo começando em 0 e áudio em 12 ms;
  - lote: cada saída a 1 ou 2 códigos do seu look.

### P4. Layout e experiência (v2.5.0)
- **Contraste AA** de todas as cores de destaque **[testado no CI]**.
- **Rótulo e 48 dp em todo elemento tocável, e um destaque por tela,** nas 5 telas principais **[testado no emulador do CI]**.
- **Fonte a 200%** sem cortar abas e títulos, com capturas no artefato **[testado no emulador do CI]**.
- **Painéis de 3 alturas e fileira de ferramentas** no Estúdio e nas Fotos:
  - gesto de recolher e reabrir **[testado no emulador do CI]** (teste das Fotos);
  - aparência e conforto **[precisa de teste no aparelho]**.
- **Início inteligente** (continuar, acesso rápido, últimos 6), **Personalizar** (tema, destaque, vibração, grade) e **ajuda "?" com desenhos nos estados vazios** **[precisa de teste no aparelho]**.
- **Movimento reduzido** quando o sistema pede, **vibração por nível** e **valores falados nos sliders:**
  - lógica **[testado no CI]**;
  - com TalkBack **[precisa de teste no aparelho]**.
- Fluidez e estética no S25U **[precisa de teste no aparelho]**.

### P5. Robustez, testes e segurança (v2.6.0)
- **Fuzz** de `.cube`, presets, TIFF, DNG e LJ92 (10 000 casos cada); os leitores de imagem foram corrigidos **[testado no CI]**.
- **Cancelamento** de vídeo e de foto sem arquivo parcial, com nova exportação em seguida **[testado no emulador do CI]**.
- **Lint rigoroso** (`warningsAsErrors`) **[testado no CI]**.
- **Manifesto endurecido** (exportados, backup, cleartext, queries) **[testado no CI]**.
- **Dependabot** e **checagem de licenças** de todas as dependências **[testado no CI]**.
- **Diagnóstico ampliado,** sem dados pessoais no registro:
  - lógica **[testado no CI]**;
  - conteúdo real **[precisa de teste no aparelho]**.
- **Atualização sem perda:** migrações **[testado no CI]**; atualização por cima da versão anterior **[testado no emulador do CI]**.

### Fora deste prompt (decisão registrada, não é pendência)
- Fixar as Actions por hash: o Dependabot mantém as versões, e os hashes não puderam ser conferidos desta sessão (D26).
- Exportação de foto em GL: a CPU continua sendo a fonte da verdade (D20, D23).

## Proteção da branch (passo a passo para o dono)
No GitHub, no navegador:
1. Abra Settings > Branches > Add branch ruleset (ou "Add rule").
2. Em "Target branches", escolha a branch padrão `claude/peaceful-wozniak-rt6v55`.
3. Marque:
   - "Restrict deletions";
   - "Block force pushes";
   - "Require status checks to pass", com os checks `build` e `emulador`.
4. Salve. O job `ultimo` continua funcionando: ele só mexe na tag `ultimo`, não na branch.

## Feito (prompt v3 e anteriores)

### Base (prompts 1 e 2, ainda valem)
- Motor de cor em Kotlin com paridade medida contra o Python: ΔE médio cerca de 4e-11 **[testado no CI]**.
- `.cube` gerados iguais aos do pack **[testado no CI]**.
- Pipeline GL (LUT RGBA32F, tetraédrica, falsa cor, zebra, escopos) **[precisa de teste no aparelho]**.
- Tema expressivo, navegação tipada, preferências, tratador de falhas, arquivos recebidos de outros apps **[testado no emulador do CI]** (navegação e preferências), aparência **[precisa de teste no aparelho]**.
- Biblioteca de LUTs (parser `.cube`, `.zip` com defesa contra zip-slip, pilha de até 3, "Meus looks") **[testado no CI]**.
  - Medido: o look em 33³ difere do 65³ por ΔE 0,09, acima da meta de 0,05; a pilha acrescenta 0,003 (D14).
- Galeria (índice, filtros, busca, grupos, prévia de TIFF 16) **[testado no CI]** e **[testado no emulador do CI]**.
- Leitor DNG, LJ92, demosaic (PSNR 47 dB), Foto Log com cinza 18% no código 540 **[testado no CI]**.

### v3 N1. Câmera removida, 4 abas (v1.1.0)
- Câmera de vídeo, câmera de foto, fusão de rajada e `core-capture` removidos. O APK pede só a lista nova de permissões. O CI verifica isso **[testado no CI]**.
- 4 abas (Estúdio, Fotos, Galeria, Mais) e cartões do Início **[testado no emulador do CI]**.
- A Sondagem não roda mais sozinha. Fica só em Mais > Diagnóstico e pede a câmera nesse momento **[precisa de teste no aparelho]**.
- "Importar o último vídeo/foto da Samsung" abre o seletor em DCIM/Camera **[precisa de teste no aparelho]**.

### v3 N2. LUTs nas Fotos e entrada PQ (v1.2.0)
- A mesma biblioteca e a mesma pilha valem nas Fotos **[testado no emulador do CI]**.
- 3 cubos gerados (1D 256, 33³, 65³) importados e compostos na prévia em 0,48 s no emulador **[testado no emulador do CI]**. Meta de 0,3 s no S25U **[precisa de teste no aparelho]**.
- Entrada PQ (HDR10) no Estúdio: cinza BT.2408 (26 nits) no código 540 **[testado no CI]**. Com vídeo real **[precisa de teste no aparelho]**.

### v3 N3. Editor de Fotos (v1.3.0)
- **"Deixar em Log"** (D20):
  - pseudo-Log de SDR com cinza em 540,7 de 1023;
  - rampa igual ao `ColorMath`;
  - "Recuperar realces" monotônico e sem mudar a matiz;
  - Ultra HDR reconstruído pelo mapa de ganho;
  - TIFF RGB 8/16;
  - faixas iguais à imagem inteira em 4096².
  
  Tudo **[testado no CI]**.
- **Modo:** Log + LUT ou Direto; Direto sem LUTs devolve a foto original **[testado no CI]**.
- **Exportação no emulador** **[testado no emulador do CI]**:
  - DNG e JPEG sintéticos → JPEG P3, Ultra HDR e Foto Log TIFF → Galeria;
  - JPEG em Direto, espelhado, com TIFF sRGB;
  - leitura de um JPEG com mapa de ganho como Ultra HDR (pico de cena 2,21 com o branco SDR em 1).
- **Precisam de teste no aparelho** **[precisa de teste no aparelho]**:
  - aparência dos controles;
  - zoom com pinça;
  - lote;
  - espelho na tela;
  - Ultra HDR real da Samsung;
  - 200 MP e o tempo de exportação.

### v3 N4. Galeria (v1.4.0)
- Chips Tudo, Vídeos, Fotos, Log, LUTs, Favoritos e "Editar de novo".
- O `.cube` salvo pelo Estúdio aparece no chip LUTs **[testado no emulador do CI]**.
- Toque, zoom e "Editar de novo" num aparelho real **[precisa de teste no aparelho]**.

### v3 N5. Acabamento (v2.0.0)
- Documentação:
  - tutorial com Log real × pseudo-Log e com o caminho para importar LUT;
  - README sem câmera;
  - roteiro `docs/TESTE_NO_APARELHO.md` reescrito para o v3;
  - relatório `docs/RELATORIO_FINAL_v3.md`.
- Busca final por "Em construção", "TODO", "em breve", "camera" e "Câmera": justificativa no relatório final.

## Pendente
- **Teste no S25U** de tudo que está marcado como **[precisa de teste no aparelho]**, pelo roteiro. O resultado volta por Mais > Diagnóstico.
- Fora do escopo do prompt v3 (decisão registrada, não é item faltando):
  - caminho GL no editor de fotos (a CPU atende, D20);
  - saída HDR PQ de vídeo;
  - Baseline Profile (D18).
- Proteção da branch e criação das tags: com o dono.

## Tags a criar pelo dono
O proxy das sessões recusa tags. No PC, dentro do repositório:
```
git fetch origin
git tag v0.2.0 f93c6e7 && git push origin v0.2.0
git tag v0.3.0 a4cda31 && git push origin v0.3.0
git tag v0.4.0 428eef0 && git push origin v0.4.0
git tag v0.5.0 1783b5b && git push origin v0.5.0
git tag v0.6.0 17f72d6 && git push origin v0.6.0
git tag v0.7.0 54242f3 && git push origin v0.7.0
git tag v1.0.0 c8d6353 && git push origin v1.0.0
git tag v1.1.0 7c19e53 && git push origin v1.1.0
git tag v1.2.0 85b90c5 && git push origin v1.2.0
git tag v1.3.0 808a08b && git push origin v1.3.0
git tag v1.4.0 63992d0 && git push origin v1.4.0
git tag v2.0.0 9e44ef3 && git push origin v2.0.0
git tag v2.1.0 ca2e0d2 && git push origin v2.1.0
git tag v2.2.0 febafff && git push origin v2.2.0
git tag v2.6.0 c937ec6 && git push origin v2.6.0
```
(`v0.1.0` já existe.) De v2.3.0 a v2.5.0 não há tag: nesses commits o job do emulador ficou vermelho (o teste novo de cada marco precisou de ajuste no commit seguinte), e o conteúdo deles está todo em v2.6.0 (c937ec6, CI todo verde, mesmo APK da `ultimo`). Cada tag dispara o CI, que cria a Release com o APK assinado. O APK de cada commit também fica nos artefatos do Actions (`ProjetoCamera-<versão>.apk`). Lembrete: se a chave do CI for renovada (cache do Actions expirado), desinstale a versão anterior antes de instalar a nova.

## Próximo passo
Rodar `docs/TESTE_NO_APARELHO.md` no S25 Ultra e mandar o Diagnóstico. As correções que vierem do aparelho viram a v2.6.x.
