# STATUS

*Atualizado: 20/12/2026, marco M1.*

Legenda: **[testado no CI]** passou em teste automatizado · **[precisa de teste no aparelho]** compila, lógica pronta, nunca rodou num S25U · **[não implementado]**.

## Feito
- M0: pesquisa, matriz de viabilidade e decisões em `docs/DECISOES.md`.
- Motor de cor em Kotlin (`core-color`): paridade com o Python ΔE médio ≈ 4e-11 (meta < 0,3) **[testado no CI]**; `.cube` 33³/65³ iguais aos do pack **[testado no CI]**; validadores do relatório (eixo cinza monótono, exposição monótona no ColorChecker, cinza 18% → 0,414/0,439) **[testado no CI]**.
- Pipeline GL (`core-gl`): LUT RGBA32F + tetraédrica em GLSL, intensidade por mistura com a Base 0, entradas Samsung Log/HLG/Apple Log/Rec.709/linear, false color, zebra no sinal gravado, peaking, escopos **[precisa de teste no aparelho]**.
- Sondagem (`probe`): inventário de todas as câmeras (inclusive físicas), todas as chaves, mapas de stream (inclusive resolução máxima), DynamicRangeProfiles, alta velocidade, codificadores (HEVC/AV1/APV, 10-bit, bitrate), GPU (YUV_target, EGL 10-bit), térmica; auto-teste real (resolução × fps × perfil, RAW, resolução máxima, codificadores) com fps medido; varredura de ruído por ISO (SENSOR_NOISE_PROFILE) com ISO recomendado; JSON + relatório para compartilhar; roda sozinha na 1ª abertura **[precisa de teste no aparelho]**.
- App: tela inicial, permissões, "Gravar em Log" (abre a Câmera Samsung + passo a passo) **[precisa de teste no aparelho]**.
- CI: lint, testes, verificação Python→golden, APK release assinado, checagem de tamanho e de ausência de INTERNET **[testado no CI]**.

## Pendente
- M2 Estúdio, M3 Câmera, M4 Foto, M5, M6 (ver roadmap em `docs/DECISOES.md`).
- Proteção da branch `main`: o dono precisa fazer em Settings > Branches (a integração desta sessão não altera regras do repositório).

## Próximo passo
M2 — Estúdio: importar, preview com look em tempo real, exportação HEVC 10-bit com áudio, fps constante, lote.
