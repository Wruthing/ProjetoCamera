"""Compara o golden.json recém-gerado pelo Python com o versionado (tolerância 1e-9)."""
import gzip, json, sys
import numpy as np

a = json.load(open(sys.argv[1]))
b = json.load(gzip.open(sys.argv[2], 'rt'))
assert a['cases'].keys() == b['cases'].keys(), 'casos diferentes'
d = max(float(np.max(np.abs(np.array(a['cases'][k]) - np.array(b['cases'][k])))) for k in a['cases'])
d = max(d, float(np.max(np.abs(np.array(a['inputs']) - np.array(b['inputs'])))))
print(f'golden: |Δ| máx = {d:.2e}')
assert d < 1e-9, 'golden.json versionado não bate com o motor Python: regenere com export_golden.py'
