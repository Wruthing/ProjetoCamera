import json, re, os
from presets import LOOKS
A='/home/claude/proj/analise'; V='/home/claude/proj/Pack_LUTs_S25U/Validacao'
t=open('relatorio_template.md').read()
cur=open(f'{A}/etapa2_curvas_log.md').read().split('```')[0].strip()
cur+="\n\nResumo: Samsung Log guarda o cinza ~40 códigos acima do Apple Log (540 × 500), tem preto em 128 (Apple 154) e ~80 códigos/stop no meio (Apple ~83). Ambos atingem 1,0 em 12,0 linear (≈ 6,06 stops acima do cinza). **Mesma folga nominal de realce** — a diferença prática está no sensor e no processamento, não na curva. Gráfico: `analise/etapa2_curvas_log.png`."
app=open(f'{A}/etapa2_filtros_apple.md').read().strip()+"\n\nGráfico: `analise/etapa2_apple_sat_por_matiz.png`. Saturação = croma Oklab saída/entrada; matiz em graus Oklab (positivo = rumo ao amarelo/verde; negativo = rumo ao magenta/vermelho para pele e rumo ao ciano para azuis)."
e3=open(f'{A}/etapa3_tabela.md').read().strip()
rows=['| Look | warm (K) | tint | g | t | cinza→luz | xw | pc_mix | hl_desat | sat | sombra | pele (força/alvo/sat) | ganhos por faixa | giros de matiz (°) | split | fade |','|'+'---|'*16]
for k,L in LOOKS.items():
    p=L['p']; sk=p['skin']; sp=p['split']
    hg=', '.join(f"{a}×{b:.2f}" for a,b in p['hue_gain'].items()) or '—'
    hs=', '.join(f"{a} {b:+.0f}" for a,b in p['hue_shift'].items() if b) or '—'
    spl=f"S{sp['shadow_ab']} H{sp['high_ab']}" if sp['amount'] else '—'
    rows.append(f"| {k} | {p['warm']:+.0f} | {p['tint']:+.3f} | {p['g']} | {p['t']} | {p['mid_out']} | {p['xw']} | {p['pc_mix']} | {p['hl_desat']} | {p['sat']} | {p['shadow_sat']} | {sk['strength']}/{sk['target']:.0f}°/{sk['sat']} | {hg} | {hs} | {spl} | {p['fade']} |")
rows.append("| 00 Base neutra | 0 | 0 | 1.10 | 0.010 | 0.12 | 12 | 1.0 (por canal) | 0 | 1 | 1 | — | — | — | — | 0 |")
params='\n'.join(rows)
d=json.load(open(f'{V}/validacao.json'))
pm=['| LUT (33³) | Cinza 18% → código | −1 / +1 stop | Contraste (código/stop) | Stops até 95% | Sat. média | Pele: matiz saída / sat | vermelho | laranja/pele | amarelo | verde | ciano | azul/céu | roxo/mag. |','|---|'+'---:|'*13]
for r in d['tudo_em_um']:
    if r['grade']!='33³': continue
    s=r['sat_por_faixa']
    pm.append(f"| {r['nome'][5:-8]} | {r['cinza18_saida']:.3f} | {r['cinza_-1st']:.3f} / {r['cinza_+1st']:.3f} | {r['contraste_meio']:.3f} | {r['stops_ate_95']:.1f} | {r['sat_media']:.2f} | {r['pele_matiz_saida']:.0f}° / {r['pele_sat']:.2f} | "+' | '.join(f"{v:.2f}" for v in s.values())+' |')
pm='\n'.join(pm)+"\n\nComparar com a tabela da seção 5.1 (mesmas métricas). Entrada de pele: 50° Oklab."
vm=open(f'{V}/VALIDACAO.md').read()
vsec=vm[vm.index('| Arquivo'):]
vsec='\n'.join(l for l in vsec.splitlines())
t=t.replace('{{CURVAS}}',cur).replace('{{APPLE}}',app).replace('{{ETAPA3}}',e3).replace('{{PARAMS}}',params).replace('{{PACKMETRICS}}',pm).replace('{{VALID}}',vsec)
assert '{{' not in t
open('/home/claude/proj/Relatorio_S25U_Look_iPhone.md','w').write(t)
print(len(t))
