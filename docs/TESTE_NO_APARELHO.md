# Roteiro de teste no S25 Ultra (cerca de 15 minutos)

Este roteiro cobre só o que o CI não consegue provar: câmera, codificador, GPU e tela do aparelho. Siga na ordem. Ao fim de cada seção, anote **ok** ou o que deu diferente. No final, mande tudo de volta pelo Diagnóstico (último passo).

Antes de começar:
- instale o APK mais recente (Releases do GitHub ou artefato do Actions);
- deixe a bateria acima de 50% e o aparelho fora do carregador.

## 1. Primeira abertura e Sondagem (2 min)
1. Abra o app. A tela "Conhecendo o seu aparelho" deve rodar a Sondagem rápida com uma barra de progresso. Depois aparece o tutorial de 3 cartões.
2. Em Mais > Sondagem, toque em **Completa** (1 a 3 min, câmera principal em todos os fps).
3. **Esperado:** o Início mostra uma linha como "Aparelho detectado: 4K60 · HLG10 · RAW 12,5 MP · HEVC 10 bits".

## 2. Estúdio com Samsung Log (3 min)
1. Início > Gravar em Samsung Log > Abrir a câmera da Samsung. Grave 10 s em Pro Vídeo com Log ligado.
2. Volte e toque em **Importar o último vídeo gravado**.
3. **Esperado:**
   - a entrada aparece como "Auto (Samsung Log)";
   - as miniaturas dos looks mostram o seu quadro;
   - o contador de fps da prévia em 4K fica em 30 ou mais.
4. Arraste o dedo na prévia (antes e depois) e segure (original).
5. Aba Exportar > Exportar vídeo. Acompanhe a fila.
6. **Esperado:** em Galeria, o vídeo exportado aparece com o selo 10 bit. Em Informações, o fps e a taxa batem. A exportação fica perto ou acima de 1× tempo real.

## 3. LUTs (2 min)
1. Mande um `.cube` para o celular (por exemplo, o LUT oficial Log para Rec.709 da Samsung) e abra pelo app Arquivos com o ProjetoCamera.
2. **Esperado:**
   - o LUT aparece na aba LUTs com a entrada "Samsung Log para saída";
   - na pilha, a prévia muda em menos de meio segundo.
3. Salve um "meu look", feche o app, reabra e aplique.

## 4. Foto Log + RAW (3 min)
1. Aba Foto, modo **Log + RAW**, lente 1×. Tire uma foto.
2. **Esperado:** em alguns segundos a Galeria mostra o DNG, a Foto Log (TIFF) e a revelada (JPEG), agrupados ("3 arquivos").
3. Modo **Máxima qualidade** numa cena escura. **Esperado:** menos ruído que a Log + RAW. Anote o tempo da fusão (notificação).
4. Abra o DNG no Lightroom e a Foto Log TIFF num editor com o LUT oficial da Samsung. **Esperado:** abrem, e o LUT da Samsung dá uma imagem natural.
5. Se Máxima resolução aparecer, tire uma foto e confira a resolução em Informações.

## 5. Revelar fotos da câmera da Samsung (2 min)
1. Abra um DNG do Expert RAW e um JPEG de 200 MP em Foto > Revelar > Abrir foto.
2. **Esperado:**
   - os dois abrem sem o app fechar;
   - o JPEG de 200 MP sai reduzido com aviso;
   - o TIFF sai na resolução total.
3. Exporte em **Ultra HDR**. **Esperado:** na Galeria do Android, com o brilho alto, os realces ficam mais brilhantes que no JPEG comum.

## 6. Câmera de vídeo (3 min)
1. Aba Câmera, formato **4K 30 HLG** (se aparecer).
2. Grave 30 s, com fala perto do microfone.
3. **Esperado:**
   - o arquivo é HEVC Main10 BT.2020/HLG (MediaInfo no PC);
   - o áudio está em sincronia no fim do clipe;
   - na Galeria aparece com 10 bit.
4. Ligue o **Auto-ETTR** numa cena com céu. **Esperado:** a zebra quase some e a exposição se ajusta sozinha.
5. Grave 5 min em 4K60 e anote se aparece o aviso térmico.
6. No vídeo gravado, toque em **Abrir no Estúdio**. **Esperado:** a entrada é reconhecida como HLG.

## 7. Mandar o resultado de volta (1 min)
1. Mais > Diagnóstico > **Compartilhar diagnóstico**. O texto inclui versão, aparelho, recursos com estado, últimos erros e a Sondagem.
2. Se o app fechou sozinho em algum momento, na abertura seguinte ele oferece **Compartilhar relatório**. Mande também.
3. Cole no chat as anotações das seções 1 a 6.
