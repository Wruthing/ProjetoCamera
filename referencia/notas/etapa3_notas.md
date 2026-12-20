# Etapa 3 — notas (2026-12-20)
Analisados em código (cartas sintéticas; ver analise/etapa3_tabela.md, etapa3_folha_contato.png, etapa3_curvas_tom.png):
- Base 0 deste projeto (analítico), ACES 1.3 e 2.0 (OCIO), AgX Base/Punchy, Khronos PBR Neutral, Filmic Blender (config EaryChow/AgX),
  conversão ingênua (clip), erro "Samsung Log como S-Log3", filtros Apple Fotos (Vívido, Vívido Quente, Dramático Quente) e
  RawTherapee Film Simulation (Portra 400, Fuji 400H, Ektar 100, Kodachrome 64) — HaldCLUT 144³/256³ 8-bit.
Não analisados (sem acesso/licença): Samsung Log->Rec709 3D v1.0 e CineLUT oficiais (download bloqueado/conta Samsung),
  Apple Log->Rec709 oficial (login de dev), LUTs pagos dos vídeos (UMARNAQ, Kirk Mihelakos), packs pagos.
Conclusões:
- Conversão ingênua: realces clipam entre +3 e +4 stops (croma cai a zero de repente) -> evitar.
- "S-Log3" no lugar de Samsung Log: cinza sai em 0.685 (~+1.9 stop claro), pele gira +11°. -> erro grave e comum.
- ACES 2.0 = mais estável em matiz (salto máx 0.3°); ACES 1.3 = mais contraste (0.171/stop) e dessatura realce rápido.
- AgX = meio-tom mais claro (0.489), rolloff suave, azuis giram -6°.
- Khronos PBR Neutral = saturado (1.24) mas só 2.6 stops até 95% (pouca folga).
- Apple Vívido = +26% sat média, amarelo +47%, magenta +42%, pele +20% e +4° rumo ao dourado, clareia meio-tom.
- Portra 400 = pele +32% e +7° (dourada), verdes -9%.
Decisões p/ o pack: curva entre ACES 2.0 e AgX (norma max(RGB) + 30% por canal), vibrance (protege croma alta),
  alvo de matiz da pele ~58° Oklab, dessaturação de realce gradual, sem clip duro.
