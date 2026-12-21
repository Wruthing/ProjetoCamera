# ProjetoCamera

App Android **pessoal** para o Galaxy S25 Ultra: um ateliê de cor para o que a câmera da Samsung grava, com o look **"iPhone vivo"** (motor de cor do Pack_LUTs_S25U, portado para Kotlin). **O app não fotografa nem filma**: quem grava é a câmera da Samsung, que é a única com Samsung Log, 50 e 200 MP (D19).

- **Estúdio:**
  - importa vídeo Samsung Log, HLG, PQ (HDR10), Apple Log ou Rec.709;
  - mostra o look em tempo real, com a sua pilha de LUTs;
  - exporta HEVC 10 bits Rec.709 com o áudio original.
- **Fotos:** editor que deixa qualquer foto em Log e aplica LUT.
  - DNG e Ultra HDR dão Log real; JPEG, HEIC, PNG, WebP e TIFF dão pseudo-Log, com "Recuperar realces".
  - Modo **Log + LUT** ou **Direto** (sem Log, só LUTs Rec.709).
  - Saídas: Foto Log TIFF 16, JPEG P3, Ultra HDR, TIFF 16 sRGB/P3/2020. Também edita em lote.
- **Galeria:** tudo o que o app produz, com antes e depois, o look usado, "Abrir no Estúdio" e "Editar de novo".
- **Mais:**
  - Biblioteca de LUTs: seus `.cube` (1D, 3D, 1D+3D, `.zip` de packs), pilha de até 3 e "Meus looks";
  - Diagnóstico, com o teste do aparelho sob demanda;
  - Armazenamento;
  - Sobre.

100% offline: o app **não** declara a permissão INTERNET e não tem telemetria.

## Instalar a versão mais nova
A cada mudança que passa em todos os testes, o GitHub Actions refaz a pré-release **`ultimo`** com o APK novo.
1. No navegador do celular, abra https://github.com/Wruthing/ProjetoCamera/releases/tag/ultimo
2. Baixe o arquivo `ProjetoCamera-...apk`.
3. Toque nele e instale por cima da versão atual.
4. Se der erro de assinatura diferente, desinstale o ProjetoCamera e instale de novo.

Para conferir a versão, abra Mais > Sobre: o hash do build tem de ser igual ao commit indicado na página da `ultimo`. O app não acessa a internet, então não avisa sozinho que há versão nova.

## Instalar no S25 Ultra (primeira vez)
1. Abra a pré-release **`ultimo`** (link acima) no celular e baixe o `.apk`.
2. Toque no arquivo baixado. Se pedir, permita "Instalar apps desconhecidos" para o navegador ou o app Arquivos.
3. Se aparecer o Play Protect, toque em "Mais detalhes > Instalar mesmo assim" (o app não é da Play Store).
4. Abra o **ProjetoCamera**. Na primeira vez ele mostra um tutorial de 3 cartões e pede acesso a fotos e vídeos. A câmera só é pedida se você rodar o teste do aparelho em Mais > Diagnóstico.
5. Se uma atualização disser "conflito de assinatura", desinstale a versão anterior e instale de novo (a chave do CI foi renovada).

Depois de instalar, siga o roteiro em `docs/TESTE_NO_APARELHO.md` e mande o resultado pelo Mais > Diagnóstico.

## Capturas de tela
O job `emulador` do CI abre o app num Android 15 (API 35) emulado, passa pelas 4 abas e salva capturas. Elas ficam no artefato `emulador-capturas-e-relatorios` de cada execução do Actions, junto com os relatórios dos testes instrumentados. As capturas não vão para o repositório porque o CI não envia commits; as do aparelho real vêm do roteiro de teste.

## Documentos
- `STATUS.md`: o que está feito (com o nível de confiança de cada item), pendente e as tags a criar.
- `docs/DECISOES.md`: pesquisa, matriz de viabilidade e decisões D0 a D26 com fontes.
- `docs/ARQUITETURA.md`: módulos e fluxos (cor, LUTs, Estúdio, Fotos, Galeria).
- `docs/TESTE_NO_APARELHO.md`: roteiro de teste no aparelho.
- `docs/RELATORIO_FINAL_v4.md`: o que ficou pronto por marco no prompt v4, o que foi medido e o que depende do aparelho (v2 e v3 ficam como histórico).
- `referencia/`: relatório e código Python do pack (fonte da verdade do motor de cor).

Licença: Apache-2.0. Fonte Inter: SIL OFL 1.1. A lista completa de terceiros está em Mais > Sobre.
