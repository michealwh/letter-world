// All artwork is drawn at startup, so the game ships with no image files.

const INK = 0x1f1b33;

export function makeTextures(scene) {
  const g = scene.make.graphics({ x: 0, y: 0 }, false);

  // --- Player: a walking envelope. Drawn white so it can be tinted per player.
  const envelope = (key, legs) => {
    g.clear();
    // legs first, so the body overlaps their tops
    g.lineStyle(3, INK, 1);
    for (const [x1, y1, x2, y2] of legs) {
      g.beginPath();
      g.moveTo(x1, y1);
      g.lineTo(x2, y2);
      g.strokePath();
    }
    g.fillStyle(0xffffff, 1);
    g.fillRoundedRect(2, 4, 36, 26, 3);
    g.lineStyle(2, 0x6f6a86, 1);
    g.strokeRoundedRect(2, 4, 36, 26, 3);
    // flap
    g.lineStyle(2, 0xb9b6c9, 1);
    g.beginPath();
    g.moveTo(3, 5);
    g.lineTo(20, 18);
    g.lineTo(37, 5);
    g.strokePath();
    // stamp
    g.fillStyle(0xd9d6e4, 1);
    g.fillRect(29, 7, 6, 7);
    // eyes, looking to the right (flipX looks left)
    g.fillStyle(INK, 1);
    g.fillCircle(19, 23, 2.2);
    g.fillCircle(27, 23, 2.2);
    g.generateTexture(key, 40, 44);
  };
  envelope('env_idle', [[14, 29, 14, 41], [26, 29, 26, 41]]);
  envelope('env_run1', [[14, 29, 9, 41], [26, 29, 31, 41]]);
  envelope('env_run2', [[14, 29, 17, 41], [26, 29, 23, 41]]);
  envelope('env_jump', [[14, 29, 11, 37], [26, 29, 29, 37]]);
  envelope('env_fall', [[14, 29, 9, 42], [26, 29, 31, 42]]);

  // --- Note paper (tinted per author) and its pin (not tinted)
  g.clear();
  g.fillStyle(0xffffff, 1);
  g.fillRect(0, 0, 24, 28);
  g.fillStyle(0xdde1ea, 1);
  g.fillTriangle(24, 20, 24, 28, 16, 28);
  g.lineStyle(1.5, 0xa9afc2, 1);
  for (const y of [9, 14, 19]) {
    g.beginPath();
    g.moveTo(4, y);
    g.lineTo(y === 19 ? 14 : 20, y);
    g.strokePath();
  }
  g.generateTexture('note', 24, 28);

  g.clear();
  g.fillStyle(0x7d1d26, 1);
  g.fillCircle(5, 6, 4);
  g.fillStyle(0xc9343f, 1);
  g.fillCircle(5, 5, 4);
  g.fillStyle(0xffffff, 0.8);
  g.fillCircle(3.6, 3.6, 1.3);
  g.generateTexture('pin', 10, 11);

  // --- Stone block tile
  g.clear();
  g.fillStyle(0x3b2f4c, 1);
  g.fillRect(0, 0, 32, 32);
  g.fillStyle(0x4f3f63, 1);
  g.fillRect(1, 1, 30, 30);
  g.fillStyle(0x65527c, 1);
  g.fillRect(1, 1, 30, 3);
  g.fillStyle(0x45375a, 1);
  g.fillRect(6, 12, 5, 3);
  g.fillRect(19, 21, 7, 3);
  g.generateTexture('stone', 32, 32);

  // --- Wooden ledge tile
  g.clear();
  g.fillStyle(0x6b4632, 1);
  g.fillRect(0, 0, 32, 14);
  g.fillStyle(0x9a6a48, 1);
  g.fillRect(0, 0, 32, 11);
  g.fillStyle(0xbb8c63, 1);
  g.fillRect(0, 0, 32, 3);
  g.fillStyle(0x5a3a28, 1);
  g.fillRect(31, 0, 1, 14);
  g.fillCircle(5, 7, 1.2);
  g.generateTexture('ledge', 32, 14);

  // --- Brick wall tile
  g.clear();
  g.fillStyle(0x553041, 1);
  g.fillRect(0, 0, 64, 32);
  const bricks = [
    [1, 1, 30, 14, 0x84505f], [33, 1, 30, 14, 0x8b5666],
    [-15, 17, 30, 14, 0x7f4b5a], [17, 17, 30, 14, 0x885362], [49, 17, 30, 14, 0x7f4b5a],
  ];
  for (const [x, y, w, h, c] of bricks) {
    g.fillStyle(c, 1);
    g.fillRect(x, y, w, h);
    g.fillStyle(0xffffff, 0.06);
    g.fillRect(x, y, w, 2);
  }
  g.generateTexture('brick', 64, 32);

  // --- Lit window
  g.clear();
  g.fillStyle(0x2d2035, 1);
  g.fillRoundedRect(0, 0, 44, 60, { tl: 20, tr: 20, bl: 2, br: 2 });
  g.fillStyle(0xf2c46d, 1);
  g.fillRoundedRect(4, 4, 36, 52, { tl: 17, tr: 17, bl: 1, br: 1 });
  g.fillStyle(0xfbe2a6, 1);
  g.fillRoundedRect(8, 8, 12, 18, { tl: 8, tr: 0, bl: 0, br: 0 });
  g.fillStyle(0x2d2035, 1);
  g.fillRect(20, 4, 4, 52);
  g.fillRect(4, 28, 36, 4);
  g.fillStyle(0x3d2d45, 1);
  g.fillRect(-2, 58, 48, 6);
  g.generateTexture('window', 48, 64);

  // --- Red post box at the spawn point
  g.clear();
  g.fillStyle(0x2d2035, 1);
  g.fillRect(14, 50, 8, 22);
  g.fillStyle(0xc9343f, 1);
  g.fillRoundedRect(0, 0, 36, 54, { tl: 18, tr: 18, bl: 3, br: 3 });
  g.fillStyle(0xe25560, 1);
  g.fillRoundedRect(3, 3, 8, 46, { tl: 6, tr: 0, bl: 2, br: 0 });
  g.fillStyle(INK, 1);
  g.fillRoundedRect(8, 20, 20, 4, 2);
  g.fillStyle(0xf3e4c4, 1);
  g.fillRect(11, 32, 14, 9);
  g.generateTexture('postbox', 36, 72);

  // --- Distant rooftops, for the parallax skyline above the wall
  g.clear();
  const roofs = [
    [0, 90, 110], [100, 60, 90], [180, 110, 120], [290, 40, 80], [360, 80, 140],
    [490, 120, 100], [580, 50, 110], [680, 95, 90], [760, 30, 130], [880, 100, 144],
  ];
  for (const [x, top, w] of roofs) {
    g.fillStyle(0x31264f, 1);
    g.fillRect(x, top + 24, w, 200 - top);
    g.fillTriangle(x - 6, top + 26, x + w / 2, top, x + w + 6, top + 26);
    g.fillRect(x + w * 0.7, top - 4, 10, 22); // chimney
    g.fillStyle(0xf2c46d, 0.85);
    for (let wy = top + 40; wy < 180; wy += 34) {
      for (let wx = x + 14; wx < x + w - 14; wx += 30) {
        if ((wx * 7 + wy * 3) % 5 < 2) g.fillRect(wx, wy, 8, 12);
      }
    }
  }
  g.generateTexture('rooftops', 1024, 200);

  g.destroy();
}

/** Stable pastel colour for a name, as a Phaser colour number. */
export function colorFor(name, lightness = 0.72) {
  let h = 0;
  for (const ch of name.toLowerCase()) h = (h * 31 + ch.codePointAt(0)) >>> 0;
  return Phaser.Display.Color.HSLToColor((h % 360) / 360, 0.62, lightness).color;
}
