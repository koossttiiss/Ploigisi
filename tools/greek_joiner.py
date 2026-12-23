"""Makes the many-language speech model lean towards Greek: letters of other alphabets get a small handicap,
and so does silence, or short words such as "ναι" are dropped. Both were tuned on real recordings."""
import sys, unicodedata
import numpy as np, onnx
from onnx import helper, numpy_helper

SRC, TOKENS, OUT = sys.argv[1:4]; HANDICAP = 6.0; SILENCE = 5.0
model = onnx.load(SRC); out = model.graph.output[0].name
size = model.graph.output[0].type.tensor_type.shape.dim[-1].dim_value
bias = np.zeros(size, np.float32); n = 0
for line in open(TOKENS, encoding='utf8'):
    t, i = line.rstrip('\n').rsplit(' ', 1)
    if t == '<blk>': bias[int(i)] = -SILENCE
    elif t.startswith('<'):
        if t != '<unk>': bias[int(i)] = -HANDICAP
    elif any(c.isalpha() and 'GREEK' not in unicodedata.name(c, '') for c in t if c != '\u2581'): bias[int(i)] = -HANDICAP; n += 1
print(size, 'outputs,', n, 'pieces of other alphabets'); assert n > 5000
for node in model.graph.node:
    for k, x in enumerate(node.output):
        if x == out: node.output[k] = out + '_raw'
model.graph.initializer.append(numpy_helper.from_array(bias, 'lean_greek'))
model.graph.node.append(helper.make_node('Add', [out + '_raw', 'lean_greek'], [out]))
onnx.save(model, OUT)
