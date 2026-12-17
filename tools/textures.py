"""Dessine les textures du mod (16x16). Usage : python tools/textures.py"""
import os, struct, zlib

OUT = os.path.join(os.path.dirname(__file__), '..', 'space-example', 'src', 'main', 'resources', 'assets',
                   'eriniumspace_example', 'textures')


def png(path, pixels):
    size = len(pixels)
    raw = b''.join(b'\x00' + b''.join(bytes(p) for p in row) for row in pixels)

    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))

    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'wb') as f:
        f.write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', size, size, 8, 6, 0, 0, 0))
                + chunk(b'IDAT', zlib.compress(raw, 9)) + chunk(b'IEND', b''))


def rgb(code, a=255):
    return (code >> 16 & 255, code >> 8 & 255, code & 255, a)


def shade(colour, delta):
    return tuple(max(0, min(255, c + delta)) for c in colour[:3]) + (colour[3],)


def plate(base):
    """Une plaque de métal : bord clair en haut à gauche, sombre en bas à droite, grain régulier."""
    out = []
    for y in range(16):
        row = []
        for x in range(16):
            c = shade(base, ((x * 7 + y * 13) % 5) - 2)
            if x == 0 or y == 0:
                c = shade(base, 26)
            if x == 15 or y == 15:
                c = shade(base, -34)
            row.append(c)
        out.append(row)
    return out


def pad_top():
    img = plate(rgb(0x4b5058))
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, y - 7.5
            r = (dx * dx + dy * dy) ** 0.5
            if 5.2 <= r < 6.4:
                img[y][x] = rgb(0xf2c14e)
            elif r < 2.2:
                img[y][x] = rgb(0x66d9ff)
    for i in (1, 2, 13, 14):
        for x, y in ((i, i), (15 - i, i)):
            img[y][x] = rgb(0xf2c14e)
    return img


def pad_side():
    img = plate(rgb(0x4b5058))
    for x in range(16):
        for y in (2, 3):
            img[y][x] = rgb(0xf2c14e) if (x + y) % 6 < 3 else rgb(0x22252a)
    return img


def console_front():
    img = plate(rgb(0x9aa0a8))
    for y in range(2, 11):
        for x in range(2, 14):
            img[y][x] = rgb(0x0d1b2a)
    for x, y in ((4, 4), (11, 3), (6, 8), (12, 8), (3, 7)):
        img[y][x] = rgb(0xdfe9f5)
    for x, y in ((8, 6), (9, 6), (8, 7), (9, 7)):
        img[y][x] = rgb(0x3f76c4)
    for x in range(5, 13):
        img[4 + (x - 5) // 2][x] = shade(rgb(0x66d9ff), -30) if x % 2 else img[4 + (x - 5) // 2][x]
    for x, colour in ((3, 0x57c46b), (6, 0xf2c14e), (9, 0xd8584a), (12, 0x66d9ff)):
        img[13][x] = rgb(colour)
        img[13][x + 1] = shade(rgb(colour), -40)
    return img


def airlock():
    img = plate(rgb(0x7d848d))
    for y in range(1, 15):
        img[y][7] = rgb(0x2a2e34)
        img[y][8] = shade(rgb(0x7d848d), 20)
    for y in range(3, 7):
        for x in list(range(3, 6)) + list(range(10, 13)):
            img[y][x] = rgb(0x66d9ff)
    for x in range(1, 15):
        for y in (11, 12):
            img[y][x] = rgb(0xf2c14e) if (x + y) % 4 < 2 else rgb(0x22252a)
    return img


def core_item():
    img = [[(0, 0, 0, 0)] * 16 for _ in range(16)]
    for y in range(16):
        for x in range(16):
            d = abs(x - 7.5) + abs(y - 7.5)
            if d <= 7:
                img[y][x] = rgb(0x4b5058) if d > 5 else rgb(0x9aa0a8) if d > 3 else rgb(0x66d9ff)
    return img


for name, image in (('block/launch_pad_top', pad_top()), ('block/launch_pad_side', pad_side()),
                    ('block/nav_console_front', console_front()), ('block/nav_console_side', plate(rgb(0x9aa0a8))),
                    ('block/airlock', airlock()), ('item/station_core', core_item())):
    png(os.path.join(OUT, *name.split('/')) + '.png', image)
