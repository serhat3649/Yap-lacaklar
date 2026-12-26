"""Hareket animasyonlarını üretir: her hareket için 20 karelik (4x5) webp. Kullanım: python3 sheet.py <çıktı klasörü> [hareket ...]"""
import sys
from math import cos, pi
from multiprocessing import Pool
import numpy as np
from PIL import Image
from m import NAMES, render
W, H, COLS, N = 440, 418, 4, 20

def make(name):
    frames = render(name, [(1 - cos(pi * i / (N - 1))) / 2 for i in range(N)], W * 2, H * 2)
    small = frames.reshape(N, H, 2, W, 2, 3).mean((2, 4)).round().astype('u1')
    sheet = np.concatenate([np.concatenate(list(small[r:r + COLS]), 1) for r in range(0, N, COLS)], 0)
    Image.fromarray(sheet).save(f'{sys.argv[1]}/{name}.webp', quality=80, method=4)

if __name__ == '__main__':
    with Pool(2) as p:
        p.map(make, sys.argv[2:] or NAMES, 1)
