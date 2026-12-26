import numpy as np
from dem import height_at

cands = [("Passo Giau", 46.4844, 12.0556), ("Pordoi", 46.4877, 11.8125),
         ("Alpe di Siusi", 46.5400, 11.6300), ("Falzarego", 46.5189, 12.0086)]
best = None
for name, la, lo in cands:
    print("##", name)
    H = np.zeros((9, 9))
    for i in range(9):
        for j in range(9):
            dlat = (i - 4) * 0.00135
            dlon = (j - 4) * 0.00135 / np.cos(np.radians(la))
            H[i, j] = height_at(la + dlat, lo + dlon, 14)
    for i in range(1, 8):
        for j in range(1, 8):
            win = H[i - 1:i + 2, j - 1:j + 2]
            rel = win.max() - win.min()
            if best is None or rel < best[0]:
                best = (rel, name, la + (i - 4) * 0.00135, lo + (j - 4) * 0.00135 / np.cos(np.radians(la)))
    print("   relief 9x9:", round(float(H.max() - H.min()), 1), "m | min", round(float(H.min())), "max", round(float(H.max())))
print("أفضل نقطة:", [round(x, 5) if isinstance(x, float) else x for x in best])
