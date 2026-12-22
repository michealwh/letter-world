// World layout. WIDTH/HEIGHT/SPAWN must match server/src/main/java/com/letterworld/game/World.java.

export const TILE = 32;
export const WIDTH = 4096;
export const HEIGHT = 960;
export const SPAWN = { x: 160, y: 820 };

/** Top of the brick wall that notes are pinned to. Above it: sky and rooftops. */
export const WALL_TOP = 224;
/** Top of the ground (row 27). */
export const GROUND_TOP = 27 * TILE;

/** Solid stone: [col, row, widthInTiles, heightInTiles]. */
export const STONE = [
  [0, 27, 128, 3],   // ground
  [38, 25, 4, 2],
  [42, 23, 4, 4],
  [77, 25, 6, 2],
  [124, 24, 4, 3],
];

/** One-way wooden ledges you can jump up through: [col, row, widthInTiles]. */
export const LEDGES = [
  [8, 24, 5], [14, 21, 4], [20, 18, 5], [27, 21, 4], [32, 24, 5],
  [47, 20, 5], [53, 17, 5], [59, 14, 6], [66, 17, 4], [71, 20, 5],
  [84, 24, 4], [89, 21, 4], [94, 18, 4], [99, 15, 5], [105, 12, 6],
  [112, 15, 4], [117, 18, 4], [121, 21, 3], [114, 24, 5],
];

/** Lit windows on the wall: [x, y] (center). */
export const WINDOWS = [
  [420, 600], [980, 470], [1560, 640], [2140, 420], [2600, 600], [3150, 480], [3720, 620],
];
