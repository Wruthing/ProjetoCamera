# STATUS

*Atualizado: 21/12/2026, marco N5 (v2.0.0) do prompt v3. Marcos v3 N1 a N5 concluídos. O app não captura mais (D19).*

Legenda:
- **[testado no CI]**: passou em teste automatizado na JVM.
- **[testado no emulador do CI]**: passou em teste instrumentado no Android 15 emulado.
- **[precisa de teste no aparelho]**: compila e a lógica está pronta, mas nunca rodou num S25U.
- **[não implementado]**

## Feito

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
git tag v2.0.0 origin/claude/peaceful-wozniak-rt6v55 && git push origin v2.0.0
```
(`v0.1.0` já existe.) Cada tag dispara o CI, que cria a Release com o APK assinado. O APK de cada commit também fica nos artefatos do Actions (`ProjetoCamera-<versão>.apk`). Lembrete: se a chave do CI for renovada (cache do Actions expirado), desinstale a versão anterior antes de instalar a nova.

## Próximo passo
Rodar `docs/TESTE_NO_APARELHO.md` no S25 Ultra e mandar o Diagnóstico. As correções que vierem do aparelho viram a v2.0.x.
