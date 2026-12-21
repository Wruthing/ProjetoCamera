# Relatório final do prompt v4 (melhorias), 21/12/2026

## Como instalar a versão mais nova
1. No navegador do celular, abra **https://github.com/Wruthing/ProjetoCamera/releases/tag/ultimo**.
2. Baixe o `ProjetoCamera-...apk` e instale por cima.
3. Se der erro de assinatura diferente, desinstale e instale de novo.

Confira em Mais > Sobre: o hash do build é o mesmo da página da `ultimo`. A pré-release é refeita pelo CI a cada mudança que passa em todos os testes (D21).

Legenda: **[testado no CI]** (JVM e build), **[testado no emulador do CI]** (Android 15 emulado, GPU por software), **[precisa de teste no aparelho]**.

## Por marco

| Marco | Versão | O que ficou pronto |
|---|---|---|
| P0 | v2.1.0 | Pré-release `ultimo` automática; versão `2.1.0-build.N+hash`; hash e branch em Sobre e no Diagnóstico; como instalar a mais nova (Sobre, tutorial, README); guarda no CI contra câmera, microfone e serviço de câmera; teste das 4 abas. |
| P1 | v2.2.0 | R8 com regras estreitas e APK menor; módulo de Baseline e Startup Profile gerado no emulador pelo workflow `perfil.yml`; Macrobenchmark; estabilidade do Compose conferida no CI; sem `collectAsState`; TIFF lido por faixas; sem `largeHeap`; caches pela memória do aparelho; StrictMode em debug; fila que sobrevive à morte do processo; partida a frio medida no aparelho. |
| P2 | v2.3.0 | Prévia em GL com proxy e refino na CPU; zoom com detalhe; desfazer e refazer com histórico; ponto nas abas alteradas e zerar; copiar e colar ajustes e sincronizar o lote; gestos (segurar, toque duplo, recolher o painel); predefinições de exportação, tamanho, qualidade e marca d'água; DNG sem GPS; escopos, recorte de realces e sombras, conta-gotas em Log. |
| P3 | v2.4.0 | Corte de início e fim com áudio; look por clipe; predefinições, pasta e padrão de nome; notificação com Abrir, Compartilhar e Ver na Galeria, tempo restante e motivo da pausa térmica; comparador de looks; avisos de entrada; cartão "O que a exportação mudou"; desfazer no Estúdio. |
| P4 | v2.5.0 | Painéis de 3 alturas e fileira de ferramentas; Início que retoma o último projeto; personalização (tema, destaque, vibração, grade); ajuda "?" e desenhos próprios; acessibilidade (valores falados, ações, 48 dp); movimento reduzido; contraste AA. |
| P5 | v2.6.0 | Fuzz dos leitores, com falhas reais corrigidas; cancelamento sem arquivos parciais; lint rigoroso; manifesto endurecido; Dependabot e checagem de licenças; Diagnóstico ampliado e sem dados pessoais; índices com versão e teste de atualização por cima. |

## O que foi medido
- **APK:**
  - 5.097.153 bytes (v2.1.0) para 4.730.413 bytes com R8, fonte em subconjunto e sem metadados;
  - depois, 5.310.535 bytes na versão final (2.6.0-build.40, com o perfil de partida e o código de P2 a P5). O limite é 60 MB.
  
  [medido]
- **Memória:** exportação de 100 MP sem `largeHeap` no emulador: memoryClass 192 MB, pico Java 103 a 127 MB, pico nativo 172 a 182 MB, conforme a rodada. [medido no emulador]
- **Baseline Profile:** gerado no emulador na 1ª tentativa, com 24.797 regras, e commitado pelo workflow. [medido]
- **Paridade da prévia GL contra a CPU:** ΔE Oklab×100 médio 0,001 (gama 2,2) e 0,11 a 0,17 (gama 2,4). A meta era menos de 0,3. [medido no emulador]
- **Editor:**
  - foto de 24 MP aberta em 6 a 8 s no emulador;
  - o primeiro quadro GL sai cerca de 3 s depois do arraste no emulador (GLES por software); os seguintes acompanham o slider.
  
  No S25U **[precisa de teste no aparelho]**.
- **Fila:** depois de `am force-stop`, voltou com os 2 itens como esperando. [medido no emulador]
- **Corte de 0,5 s a 1,5 s:** 24 quadros, 1015 ms, vídeo em 0 e áudio em 12 ms. **Lote:** cada saída a 1 ou 2 códigos do seu look. [medido no emulador]
- **Fuzz** (10 000 casos cada): TIFF 2,2 s, DNG 2,0 s, LJ92 0,1 s, sem exceções soltas depois das correções. [medido]
- **Contraste:** todos os pares de texto das 5 cores de destaque passam AA (4,5:1). [testado no CI]
- **CI:** cerca de 9 a 13 min, com os jobs em paralelo (meta abaixo de 25 min). [medido]

## O que depende do aparelho
- Fluidez a 120 Hz da prévia GL e da rolagem.
- Partida a frio abaixo de 1,5 s (o Diagnóstico mostra a medição).
- HEVC 10 bits real e velocidade de exportação em 4K.
- Ultra HDR real da Samsung e 200 MP.
- Gestos, TalkBack e aparência.
- Gravação numa pasta escolhida (SAF).
- Ações da notificação.

Roteiro: `docs/TESTE_NO_APARELHO.md`, seções 0, 0b, 1 a 8 (cerca de 30 minutos).

## Decisões novas
D21 (entrega pela `ultimo`), D22 (desempenho), D23 (editor de Fotos), D24 (Estúdio), D25 (layout), D26 (robustez).

## O que não foi feito neste prompt, e por quê
- **PR por marco:** a branch padrão do repositório é a própria branch da sessão (D13, D21), então não há para onde abrir PR. A `ultimo` cumpre o papel de entrega. Os PRs que existem agora são do Dependabot.
- **Actions fixadas por hash:** ficaram na versão principal (`@v4`). O Dependabot já abriu o PR de atualização (D26).
