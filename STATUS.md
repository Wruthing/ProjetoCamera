# STATUS

*Atualizado: 20/12/2026, marco N6 (v1.0.0) do prompt v2. Todos os marcos N1 a N6 concluídos; CI verde (jobs `build` e `emulador`).*

Legenda:
- **[testado no CI]**: passou em teste automatizado na JVM.
- **[testado no emulador do CI]**: passou em teste instrumentado no Android 15 emulado.
- **[precisa de teste no aparelho]**: compila e a lógica está pronta, mas nunca rodou num S25U.
- **[não implementado]**

## Feito

### Base (antes do prompt v2)
- Motor de cor em Kotlin com paridade medida contra o Python: ΔE médio cerca de 4e-11 **[testado no CI]**.
- `.cube` gerados iguais aos do pack **[testado no CI]**.
- Pipeline GL (LUT RGBA32F, tetraédrica, falsa cor, zebra, foco, escopos) **[precisa de teste no aparelho]**.
- Sondagem (inventário, auto-teste, varredura de ruído) **[precisa de teste no aparelho]**.

### N1. Fundação de UI (v0.3.0)
- AGP 9.5.3, Gradle 9.9.4, compileSdk 37.2, Material 3 1.5.0 Expressive **[testado no CI]**.
- Tema, componentes, ícones, fonte Inter, tela de abertura, ícone adaptativo **[precisa de teste no aparelho]**.
- Navegação tipada com 5 abas e trilho em tela larga **[testado no emulador do CI]** (navegação), aparência **[precisa de teste no aparelho]**.
- Estúdio em ViewModel + painéis, estado que sobrevive a recriar a Activity **[testado no emulador do CI]**. Antes e depois, miniaturas reais **[precisa de teste no aparelho]**.
- Preferências lembradas **[testado no CI]**. Tratador de falhas, Diagnóstico, arquivos recebidos de outros apps **[precisa de teste no aparelho]**.

### N2. Biblioteca de LUTs (v0.4.0)
- Parser `.cube` robusto, biblioteca com `.zip` e defesa contra zip-slip, pilha de até 3 LUTs, presets portáveis **[testado no CI]**.
- Importar e compor a prévia num Android real **[testado no emulador do CI]**: 0,3 s no emulador (meta de 0,3 s no S25U **[precisa de teste no aparelho]**).
- Telas da biblioteca, arrastar para reordenar, desfazer de 8 s **[precisa de teste no aparelho]**.
- Medido: o próprio look em 33³ difere do 65³ por ΔE 0,09, acima da meta de 0,05 do prompt; a pilha acrescenta 0,003 (D14).

### N3. Galeria (v0.5.0)
- Índice, reindexação, órfãos, filtros, busca, agrupamento **[testado no CI]**.
- Listar o que o app produziu e a prévia de TIFF 16 bits **[testado no emulador do CI]**.
- Grade, detalhe com zoom e vídeo, antes e depois, excluir pelo sistema, Abrir no Estúdio e Revelar de novo com o look restaurado **[precisa de teste no aparelho]**.

### N4. Foto Log + RAW (v0.6.0)
- `core-image` **[testado no CI]**:
  - TIFF, LJ92, leitor DNG;
  - cor do DNG, demosaic (PSNR 47 dB);
  - Foto Log com cinza 18% no código 540;
  - fusão (deslocamento recuperado, ruído ×1,82 com 4 quadros; 8 × 12,5 MP em 1,2 s na JVM).
- Revelar DNG e JPEG sintéticos com JPEG Display P3, Ultra HDR e Foto Log TIFF, todos na Galeria **[testado no emulador do CI]**.
- Câmera da Foto (Log + RAW, Máxima qualidade, Retrato, Noite, Máxima resolução, JPEG, manual), DNG pelo `DngCreator`, fusão no aparelho, aparência do Ultra HDR **[precisa de teste no aparelho]**.

### N5. Câmera de vídeo (v0.7.0)
- Auto-ETTR (lógica) e formatos **[testado no CI]**.
- Gravação HLG10 HEVC 10 bits, áudio AAC com medidores, monitor com o look, serviço câmera+microfone, térmica, "Importar o último vídeo gravado" **[precisa de teste no aparelho]**.

### N6. Acabamento (v1.0.0)
- Tutorial, Mais > Armazenamento e Sobre (licenças) **[testado no emulador do CI]** (as 5 abas e Mais abrem), conteúdo **[precisa de teste no aparelho]**.
- Job `emulador` no CI. Fecha a pendência antiga "teste instrumentado do transcodificador": o Transcoder exporta vídeo sintético no emulador pelo caminho H.264/8 bits, porque o emulador não tem HEVC; o HEVC 10 bits **[precisa de teste no aparelho]**.
- Roteiro `docs/TESTE_NO_APARELHO.md` e relatório `docs/RELATORIO_FINAL_v2.md`.

## Pendente
- **Teste no S25U** de tudo que está marcado acima como **[precisa de teste no aparelho]**, pelo roteiro de 15 minutos. O resultado volta por Mais > Diagnóstico.
- Fora do escopo do prompt v2:
  - entrada PQ/HDR10 no Estúdio **[não implementado]**;
  - caminho GL no revelador de fotos (a CPU atende, D16);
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
git tag v1.0.0 origin/claude/peaceful-wozniak-rt6v55 && git push origin v1.0.0
```
(`v0.1.0` já existe.) Cada tag dispara o CI, que cria a Release com o APK assinado. O APK de cada marco também fica nos artefatos do Actions (`ProjetoCamera-<versão>.apk`). Lembrete: se a chave do CI for renovada (cache do Actions expirado), desinstale a versão anterior antes de instalar a nova.

## Próximo passo
Rodar `docs/TESTE_NO_APARELHO.md` no S25 Ultra e mandar o Diagnóstico. As correções que vierem do aparelho viram a v1.0.x.
