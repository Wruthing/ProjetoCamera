# ProjetoCamera

App Android **pessoal** para o Galaxy S25 Ultra. Ele extrai o máximo da câmera dentro do que a Samsung libera para apps de terceiros e aplica o look **"iPhone vivo"** (motor de cor do Pack_LUTs_S25U, portado para Kotlin).

- **Estúdio:**
  - importa vídeo Samsung Log (gravado no app da Samsung), HLG, Apple Log ou Rec.709;
  - mostra o look em tempo real, com a sua pilha de LUTs;
  - exporta HEVC 10 bits Rec.709 com o áudio original.
- **Foto:**
  - Log + RAW no mesmo clique: DNG, Foto Log TIFF 16 bits e foto revelada;
  - fusão de rajada RAW (Máxima qualidade, Retrato, Noite);
  - Revelar para DNG, JPEG de 50 e 200 MP e Ultra HDR.
- **Câmera:** vídeo manual em HLG 10 bits com monitor profissional (zebra, falsa cor, histograma em stops, forma de onda) e Auto-ETTR.
- **Galeria:** tudo o que o app produz, com antes e depois, o look usado e "Abrir no Estúdio".
- **Biblioteca de LUTs:** seus `.cube` (1D, 3D, 1D+3D, `.zip` de packs) com espaço de entrada, pilha de até 3 e "Meus looks".
- **Sondagem:** descobre e testa o que o aparelho libera. O app liga ou esconde recursos com base nela.

100% offline: o app **não** declara a permissão INTERNET e não tem telemetria.

## Instalar no S25 Ultra
1. Abra a página de **Releases** do repositório no celular e baixe o `ProjetoCamera-x.y.z.apk` mais recente. Sem Release, use o artefato da última execução do **Actions** (precisa estar logado no GitHub).
2. Toque no arquivo baixado. Se pedir, permita "Instalar apps desconhecidos" para o navegador ou o app Arquivos.
3. Se aparecer o Play Protect, toque em "Mais detalhes > Instalar mesmo assim" (o app não é da Play Store).
4. Abra o **ProjetoCamera**. Na primeira vez ele roda a Sondagem rápida e mostra um tutorial de 3 cartões.
5. Se uma atualização disser "conflito de assinatura", desinstale a versão anterior e instale de novo (a chave do CI foi renovada).

Depois de instalar, siga o roteiro de 15 minutos em `docs/TESTE_NO_APARELHO.md` e mande o resultado pelo Mais > Diagnóstico.

## Capturas de tela
O job `emulador` do CI abre o app num Android 15 (API 35) emulado, passa pelas 5 abas e salva capturas. Elas ficam no artefato `emulador-capturas-e-relatorios` de cada execução do Actions, junto com os relatórios dos testes instrumentados. As capturas não vão para o repositório porque o CI não envia commits; as do aparelho real vêm do roteiro de teste.

## Documentos
- `STATUS.md`: o que está feito (com o nível de confiança de cada item), pendente e as tags a criar.
- `docs/DECISOES.md`: pesquisa, matriz de viabilidade e decisões D0 a D18 com fontes.
- `docs/ARQUITETURA.md`: módulos e fluxos (cor, LUTs, Galeria, Foto, Câmera).
- `docs/TESTE_NO_APARELHO.md`: roteiro de teste no aparelho.
- `docs/RELATORIO_FINAL_v2.md`: o que ficou pronto por marco e o que depende do aparelho.
- `referencia/`: relatório e código Python do pack (fonte da verdade do motor de cor).

Licença: Apache-2.0. Fonte Inter: SIL OFL 1.1. A lista completa de terceiros está em Mais > Sobre.
