# STATUS

*Atualizado: 20/12/2026, marco N1 (v0.3.0) do prompt v2.*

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

## Pendente
- **Telas provisórias até N4/N5:** as abas Foto e Câmera só oferecem abrir a câmera da Samsung. A aba Galeria mostra só o último arquivo. Isso é substituído nos próximos marcos.
- N2 Biblioteca de LUTs, N3 Galeria, N4 Foto Log + RAW, N5 Câmera de vídeo, N6 Acabamento.
- Pendências antigas que continuam:
  - teste instrumentado do transcodificador (N6, emulador no CI);
  - entrada PQ/HDR10 **[não implementado]**;
  - conferir no S25U: preview 4K ≥ 30 fps, exportação 4K24 ≥ 1× tempo real, rotação em retrato, 10 bits real, etiqueta de cor do Samsung Log.

## Tags a criar pelo dono
O proxy das sessões recusa tags. No PC, dentro do repositório:
```
git fetch origin
git tag v0.2.0 f93c6e7 && git push origin v0.2.0
git tag v0.3.0 <commit do N1, ver git log> && git push origin v0.3.0
```
(`v0.1.0` já existe.) Cada tag dispara o CI, que cria a Release com o APK assinado. Lembrete: se a chave do CI for renovada (cache expirado), desinstale a versão anterior antes de instalar a nova.

## Próximo passo
N2: biblioteca de LUTs próprios (parser robusto, importação de `.cube` e `.zip`, espaço de entrada, pilha de até 3 LUTs com intensidade, presets do usuário).
