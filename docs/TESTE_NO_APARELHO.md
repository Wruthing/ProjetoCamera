# Roteiro de teste no S25 Ultra (v3, cerca de 20 minutos)

Este roteiro cobre só o que o CI não consegue provar: o codificador HEVC 10 bits, a GPU, a tela, os arquivos reais da câmera da Samsung e o tempo de processamento. Siga na ordem. Ao fim de cada seção, anote **ok** ou o que deu diferente. No final, mande tudo pelo Diagnóstico (seção 8).

Antes de começar:
- instale o APK mais recente (Releases do GitHub ou artefato do Actions);
- deixe a bateria acima de 50% e o aparelho fora do carregador;
- na câmera da Samsung, deixe prontos:
  - 10 s de vídeo em Pro Vídeo com **Samsung Log** ligado;
  - 1 DNG (Pro com RAW, ou Expert RAW);
  - 1 JPEG ou HEIC comum;
  - 1 foto de 200 MP.

## 0. Instalar pela release `ultimo` (2 min)
1. No navegador do celular, abra https://github.com/Wruthing/ProjetoCamera/releases/tag/ultimo e baixe o `.apk`.
2. Instale por cima. Se der erro de assinatura diferente, desinstale e instale de novo.
3. **Esperado:** em Mais > Sobre, a linha "Build <hash> de <data>, branch ..." mostra o mesmo hash da página da `ultimo`.

## 0b. Partida a frio (1 min)
1. Feche o app pela tela de recentes (arraste para cima). Espere 10 s e abra de novo. Repita 3 vezes.
2. Mais > Diagnóstico. **Esperado:** a linha "Partida a frio: última ... ms, mediana ... ms". A meta é a mediana abaixo de 1500 ms.

## 1. Primeira abertura (1 min)
1. Abra o app. Aparece o tutorial de 4 cartões (o último explica como instalar a versão mais nova); depois, o pedido de acesso a fotos e vídeos e às notificações. **A câmera não deve ser pedida.**
2. **Esperado:** 4 abas embaixo: Estúdio, Fotos, Galeria, Mais. O Início tem os cartões Estúdio, Fotos, Galeria e Gravar em Samsung Log.

## 2. Estúdio com vídeo Samsung Log (4 min)
1. Início > Gravar em Samsung Log > **Importar o último vídeo gravado**. O seletor deve abrir já na pasta da câmera (DCIM/Camera).
2. **Esperado:**
   - a entrada aparece como "Auto (Samsung Log)";
   - as miniaturas dos looks mostram o seu quadro;
   - o contador de fps da prévia em 4K fica em 30 ou mais.
3. Arraste o dedo na prévia (antes e depois) e segure (original).
4. Aba Exportar > Exportar vídeo. Acompanhe a fila.
5. **Esperado:** na Galeria, o vídeo exportado aparece com o selo 10 bit. Em Informações, o fps e a taxa batem com o original. A exportação fica perto ou acima de 1× tempo real.
6. Se tiver um vídeo HDR10+ da câmera, abra no Estúdio. A entrada deve aparecer como "PQ HDR10" e o cinza não pode ficar escuro nem estourado.

## 2b. Corte, look por clipe e notificação (4 min)
1. Importe 2 vídeos. No primeiro, aba Exportar > Corte: arraste as alças para ficar com 3 s. A linha embaixo mostra a duração e o tamanho estimado.
2. No primeiro, escolha um look. No segundo, outro look. Toque no primeiro de novo: o look dele volta.
3. Aba Look > Comparar looks > 4 painéis. Toque num painel: o look muda.
4. Predefinição "Leve 1080p". Exporte os dois.
5. **Esperado:**
   - a fila mostra o look de cada item, com o tempo restante;
   - no fim, a notificação mostra o resumo;
   - com um vídeo só, aparecem Abrir, Compartilhar e Ver na Galeria;
   - na Galeria, Informações do vídeo mostra o corte e o cartão "O que a exportação mudou".
6. Desfazer e refazer no topo do Estúdio. Toque longo em Desfazer abre o histórico.

## 3. LUT importado (2 min)
1. Mande um `.cube` para o celular (por exemplo, o LUT oficial Log para Rec.709 da Samsung) e abra pelo app Arquivos com o ProjetoCamera. Ou use Mais > Biblioteca de LUTs > Importar.
2. **Esperado:**
   - o LUT aparece na biblioteca com a entrada "Samsung Log para saída";
   - na aba LUTs do Estúdio, ao adicionar, a prévia muda em menos de meio segundo.
3. Na aba Fotos, abra qualquer foto, vá na aba LUTs e adicione o mesmo LUT.
4. Salve um "meu look", feche o app, reabra e aplique.

## 4. Foto DNG (3 min)
1. Fotos > ícone de pasta (Importar a última foto da Samsung) > escolha o DNG.
2. **Esperado:**
   - "Entrada: DNG linear (RAW)" e a linha "Log real";
   - o modo Direto aparece desligado, com o motivo;
   - o conta-gotas num cinza neutraliza a cor.
3. Toque em Antes e depois: à esquerda a Foto Log (achatada), à direita com o look.
4. Na aba Saídas, deixe Foto Log TIFF e JPEG P3 e toque em Salvar.
5. **Esperado:** os dois arquivos aparecem na Galeria, agrupados. A Foto Log TIFF abre em outro editor (Lightroom, Snapseed) com aspecto achatado.

## 5. Foto JPEG ou HEIC (3 min)
1. Fotos > abrir foto > o JPEG ou HEIC comum.
2. **Esperado:**
   - a linha "Pseudo-Log", com o aviso de que realces perdidos não voltam;
   - o modo Log + LUT com CORINGA 70%;
   - antes e depois já ligado, com "Original" de um lado;
   - "Recuperar realces" em 50%.
3. Leve "Recuperar realces" a 0 e a 100% olhando um céu ou uma luz forte. O tom não pode mudar de cor; só o brilho perto do branco.
4. Troque para **Direto**. A aba Look deve avisar que o look não vale, e só LUTs Rec.709 mudam a foto.
5. Na aba Recorte, toque em **Espelhar**. Faça pinça na foto (zoom até 8×) e toque duas vezes para voltar.
6. Abra 3 fotos de uma vez (lote) e toque em Salvar. As 3 devem ir para a fila de exportação.
7. Se tiver uma foto **Ultra HDR** da câmera, abra: a linha deve dizer "Log real" e "Ultra HDR (SDR com mapa de ganho)", e as luzes fortes devem guardar detalhe na Foto Log.

## 5b. Editor em tempo real (3 min)
1. Abra uma foto de 50 MP. Arraste a Exposição devagar e depressa.
2. **Esperado:**
   - a foto acompanha o dedo sem engasgar;
   - ao soltar, aparece "Refinando" por um instante e a foto fica um pouco mais nítida.
3. Faça três mudanças, segure Desfazer (toque longo) e escolha o primeiro passo do histórico. Gire o celular: o histórico continua.
4. Segure a foto: aparece o original. Toque duas vezes: vai para 100%. Toque duas vezes de novo: volta ao quadro.
5. Com zoom, espere meio segundo: a área visível fica nítida (detalhe).
6. Arraste a alça do painel para baixo: fica só um slider sobre a foto. Arraste para cima.
7. Menu > Copiar ajustes. Abra outra foto, Menu > Colar ajustes, só Look.
8. Saídas > "Redes (JPEG 1080×1350)". Exporte e confira o tamanho na Galeria.
9. Saídas: escreva uma marca d'água. Exporte um JPEG e confira o texto no canto.

## 6. Foto de 200 MP (3 min)
1. Fotos > abrir a foto de 200 MP.
2. **Esperado:** a prévia aparece em poucos segundos, sem o app fechar.
3. Saídas: Foto Log TIFF 16 bits e JPEG P3. Salvar. Anote quanto tempo leva.
4. **Esperado:** o JPEG sai limitado a 64 MP, com aviso; o TIFF sai na resolução total. A notificação de exportação aparece e some ao terminar.

## 7. Galeria (2 min)
1. Galeria: passe pelos chips Tudo, Vídeos, Fotos, Log, LUTs e Favoritos.
2. Abra a foto JPEG salva na seção 5 e toque em **Editar de novo**. A aba Fotos deve abrir com a mesma foto e o mesmo look.
3. Abra o vídeo exportado e toque em **Abrir no Estúdio**.
4. No Estúdio, aba LUTs > Salvar a combinação como .cube. O `.cube` deve aparecer no chip LUTs.

## 7b. Aparência e acessibilidade (3 min)
1. Mais > Personalizar:
   - troque a cor de destaque para Azul e o tema para Claro: Início, Galeria e Mais mudam, mas Estúdio e Fotos continuam escuros;
   - escolha a grade Grande e confira na Galeria.
2. Início: o cartão "Continuar de onde parou" abre a última foto ou vídeo. A faixa mostra os últimos 6 itens.
3. Fotos: arraste a alça do painel para cima (aberto) e para baixo (recolhido). Na aba Cor, toque em "Saturação" na fileira de ferramentas: só aquele slider aparece, grande.
4. Ligue o TalkBack e passe o dedo no slider de Exposição: deve dizer "Exposição, mais ... EV".
5. Configurações > Acessibilidade > Remover animações: a troca de abas fica instantânea.
6. Configurações > Tamanho da fonte no máximo: as abas e os títulos não cortam.

## 8. Diagnóstico (2 min)
1. Mais > Diagnóstico > **Rodar teste do aparelho**. Agora, e só agora, o app pede a câmera. Permita.
2. **Esperado:** o teste rápido termina e o Início mostra a linha do aparelho (HEVC 10 bits, 4K, GPU 10 bits).
3. Toque em Relatório completo e compartilhe o texto, junto com as suas anotações das seções 1 a 7.
