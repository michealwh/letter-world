import { TILE, WIDTH, HEIGHT, WALL_TOP, GROUND_TOP, STONE, LEDGES, WINDOWS } from './level.js';
import { makeTextures, colorFor } from './textures.js';

const GRAVITY = 1400;
const RUN_SPEED = 250;
const JUMP_SPEED = 620;
const MAX_FALL = 900;
const COYOTE_TIME = 0.1;
const JUMP_BUFFER = 0.12;
const SEND_INTERVAL_MS = 66;
const READ_DISTANCE = 56;
const LABEL_STYLE = {
  fontFamily: '"Atkinson Hyperlegible", sans-serif',
  fontSize: '14px',
  fontStyle: 'bold',
  color: '#ffffff',
  stroke: '#1f1b33',
  strokeThickness: 4,
};

export function startGame({ net, ui, welcome, onReady }) {
  return new Phaser.Game({
    type: Phaser.AUTO,
    parent: 'game',
    transparent: true,
    roundPixels: true,
    scale: { mode: Phaser.Scale.RESIZE, width: window.innerWidth, height: window.innerHeight },
    physics: { default: 'arcade', arcade: { gravity: { y: GRAVITY }, debug: false } },
    scene: [new GameScene({ net, ui, welcome, onReady })],
  });
}

class GameScene extends Phaser.Scene {
  constructor(deps) {
    super('game');
    this.deps = deps;
  }

  create() {
    const { net, ui, welcome } = this.deps;
    this.net = net;
    this.ui = ui;
    this.remotes = new Map();
    this.notes = new Map();
    this.myId = null;
    this.server = null;
    this.limits = { maxNoteLength: 500, noteCooldownMs: 10000, noteSpacing: 36 };
    this.lastNoteAt = 0;
    this.lastSent = null;
    this.sendClock = 0;
    this.coyote = 0;
    this.jumpBuffer = 0;
    this.dropUntil = 0;
    this.nearNote = null;

    makeTextures(this);
    this.buildWorld();
    this.buildPlayer(welcome.you);
    this.buildInput();
    this.buildCamera();

    this.tooltip = this.add
      .text(0, 0, '', { ...LABEL_STYLE, fontSize: '13px', fontStyle: 'normal' })
      .setOrigin(0.5, 1)
      .setDepth(30)
      .setResolution(2)
      .setVisible(false);

    this.applyWelcome(welcome);
    ui.onWrite = () => this.openComposer();
    ui.onSuggest = () => this.net.send({ t: 'suggest' });
    this.time.addEvent({ delay: 1000, loop: true, callback: () => this.refreshHud() });
    this.deps.onReady(this);
  }

  // ---------------------------------------------------------------- world

  buildWorld() {
    // skyline, drifting slower than the wall
    this.add.tileSprite(0, WALL_TOP - 200, WIDTH, 200, 'rooftops').setOrigin(0).setScrollFactor(0.5, 1).setDepth(0);
    // the wall itself
    this.add.tileSprite(0, WALL_TOP, WIDTH, GROUND_TOP - WALL_TOP, 'brick').setOrigin(0).setDepth(1);
    this.add.rectangle(0, WALL_TOP - 6, WIDTH, 10, 0x3b2f4c).setOrigin(0).setDepth(1);
    this.add.rectangle(0, WALL_TOP - 8, WIDTH, 3, 0x65527c).setOrigin(0).setDepth(1);

    for (const [x, y] of WINDOWS) this.add.image(x, y, 'window').setDepth(1);

    this.add.image(96, GROUND_TOP, 'postbox').setOrigin(0.5, 1).setDepth(2);
    this.add
      .text(330, 700, 'Leave a note.\nRead a note.', {
        fontFamily: '"Caveat", cursive',
        fontSize: '46px',
        fontStyle: 'bold',
        color: '#f6dfe6',
        align: 'center',
        lineSpacing: -8,
      })
      .setOrigin(0.5)
      .setAlpha(0.5)
      .setAngle(-3)
      .setDepth(1)
      .setResolution(2);

    this.solids = this.physics.add.staticGroup();
    for (const [col, row, w, h] of STONE) {
      const ts = this.add.tileSprite((col + w / 2) * TILE, (row + h / 2) * TILE, w * TILE, h * TILE, 'stone');
      ts.setDepth(4);
      this.solids.add(ts);
    }

    this.ledges = this.physics.add.staticGroup();
    for (const [col, row, w] of LEDGES) {
      const ts = this.add.tileSprite((col + w / 2) * TILE, row * TILE + 7, w * TILE, 14, 'ledge');
      ts.setDepth(4);
      this.ledges.add(ts);
    }

    this.physics.world.setBounds(0, 0, WIDTH, HEIGHT);
  }

  buildPlayer(you) {
    const p = this.physics.add.sprite(you.x, you.y, 'env_idle');
    p.setDepth(12);
    p.body.setSize(28, 38).setOffset(6, 5);
    p.body.setMaxVelocityY(MAX_FALL);
    p.setCollideWorldBounds(true);
    p.setTint(colorFor(you.username));
    this.player = p;
    this.myName = you.username;
    this.myLabel = this.add.text(p.x, p.y - 30, you.username, LABEL_STYLE).setOrigin(0.5, 1).setDepth(13).setResolution(2);

    this.physics.add.collider(p, this.solids);
    // Ledges are one-way: you land on them from above and can jump up through them.
    this.physics.add.collider(p, this.ledges, null, (player, ledge) => {
      return (
        this.time.now > this.dropUntil &&
        player.body.velocity.y >= 0 &&
        player.body.bottom <= ledge.body.top + 16
      );
    });
  }

  buildInput() {
    const kb = this.input.keyboard;
    // capture=false so keys still reach text fields when a dialog is open
    this.keys = kb.addKeys(
      {
        left: 'LEFT', right: 'RIGHT', up: 'UP', down: 'DOWN',
        a: 'A', d: 'D', w: 'W', s: 'S', space: 'SPACE', e: 'E', n: 'N',
      },
      false,
    );
    // preventDefault stops the key itself from being typed into the dialog that opens
    kb.on('keydown-N', (event) => {
      if (this.ui.isModalOpen()) return;
      event.preventDefault();
      this.openComposer();
    });
    kb.on('keydown-E', (event) => {
      if (this.ui.isModalOpen() || !this.nearNote) return;
      event.preventDefault();
      this.readNote(this.nearNote.note);
    });
    // Keep the page from scrolling on arrows/space while playing.
    window.addEventListener('keydown', (e) => {
      if (this.ui.isModalOpen()) return;
      if (['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight', ' '].includes(e.key)) e.preventDefault();
    });
  }

  buildCamera() {
    const cam = this.cameras.main;
    cam.setBounds(0, 0, WIDTH, HEIGHT);
    cam.startFollow(this.player, true, 0.12, 0.12, 0, 60);
    const fit = () => {
      const h = this.scale.height;
      // Show about 720px of world height, never more than the whole world.
      const zoom = Math.max(Math.min(Math.max(h / 720, 0.75), 2), h / HEIGHT);
      cam.setZoom(zoom);
    };
    fit();
    this.scale.on('resize', fit);
  }

  // ---------------------------------------------------------------- server state

  applyWelcome(msg) {
    this.myId = msg.you.id;
    this.server = msg.server;
    Object.assign(this.limits, msg.world);

    for (const id of [...this.remotes.keys()]) this.removeRemote(id);
    for (const view of this.notes.values()) {
      view.paper.destroy();
      view.pin.destroy();
    }
    this.notes.clear();
    this.nearNote = null;
    this.ui.readHint(false);

    for (const note of msg.notes) this.addNote(note);
    for (const player of msg.players) this.addRemote(player);
    this.refreshHud();
  }

  handle(msg) {
    switch (msg.t) {
      case 'join':
        if (msg.player.id !== this.myId) this.addRemote(msg.player);
        break;
      case 'leave':
        this.removeRemote(msg.id);
        break;
      case 'moves':
        for (const m of msg.p) {
          if (m.i === this.myId) continue;
          let r = this.remotes.get(m.i);
          if (!r) r = this.addRemote({ id: m.i, username: m.n, x: m.x, y: m.y, f: m.f, a: m.a });
          r.tx = m.x;
          r.ty = m.y;
          r.vx = m.vx;
          r.vy = m.vy;
          r.f = m.f;
          r.a = m.a;
          r.updatedAt = this.time.now;
        }
        break;
      case 'note': {
        const isNew = !this.notes.has(msg.note.id);
        this.addNote(msg.note);
        if (msg.note.author === this.myName && this.ui.isComposerWaiting()) {
          this.lastNoteAt = Date.now();
          this.ui.composerDone();
        } else if (isNew && msg.note.author !== this.myName) {
          this.flashNote(msg.note.id);
        }
        this.refreshHud();
        break;
      }
      case 'ideas':
           this.ui.showIdeas(msg.ideas);
           break;
      default:
        break;
    }
  }

  handleError(msg) {
    if (msg.code.startsWith('ideas_')) {
      this.ui.ideasError(msg.message);
      return;
    }
    if (this.ui.isComposerWaiting()) this.ui.composerError(msg.message);
    else this.ui.toast(msg.message);
  }

  currentPosition() {
    return { x: Math.round(this.player.x), y: Math.round(this.player.y) };
  }

  // ---------------------------------------------------------------- remote players

  addRemote(p) {
    const existing = this.remotes.get(p.id);
    if (existing) return existing;
    const sprite = this.add.image(p.x, p.y, 'env_idle').setDepth(10).setTint(colorFor(p.username));
    const label = this.add.text(p.x, p.y - 30, p.username, LABEL_STYLE).setOrigin(0.5, 1).setDepth(11).setResolution(2);
    const r = { id: p.id, name: p.username, sprite, label, tx: p.x, ty: p.y, vx: 0, vy: 0, f: p.f ?? 1, a: p.a ?? 'idle', updatedAt: this.time.now };
    this.remotes.set(p.id, r);
    this.refreshHud();
    return r;
  }

  removeRemote(id) {
    const r = this.remotes.get(id);
    if (!r) return;
    r.sprite.destroy();
    r.label.destroy();
    this.remotes.delete(id);
    this.refreshHud();
  }

  // ---------------------------------------------------------------- notes

  addNote(note) {
    if (this.notes.has(note.id)) return;
    const tilt = ((note.id * 37) % 13) - 6;
    const paper = this.add.image(note.x, note.y, 'note').setDepth(3).setAngle(tilt).setTint(colorFor(note.author, 0.88));
    const pin = this.add.image(note.x + 1, note.y - 13, 'pin').setDepth(3);
    paper.setInteractive({ useHandCursor: true });
    paper.on('pointerover', () => {
      paper.setScale(1.2);
      this.tooltip.setText(`from ${note.author}`).setPosition(note.x, note.y - 20).setVisible(true);
    });
    paper.on('pointerout', () => {
      if (this.nearNote?.note.id !== note.id) paper.setScale(1);
      this.tooltip.setVisible(false);
    });
    paper.on('pointerup', () => {
      if (!this.ui.isModalOpen()) this.readNote(note);
    });
    this.notes.set(note.id, { note, paper, pin });
  }

  readNote(note) {
    this.ui.showNote(note, note.author === this.myName);
  }

  flashNote(id) {
    const view = this.notes.get(id);
    if (!view) return;
    this.tweens.add({ targets: view.paper, scale: { from: 1.8, to: 1 }, duration: 450, ease: 'Back.Out' });
  }

  openComposer() {
    const wait = this.limits.noteCooldownMs - (Date.now() - this.lastNoteAt);
    if (wait > 0) {
      this.ui.toast(`You can pin another note in ${Math.ceil(wait / 1000)}s.`);
      return;
    }
    const x = this.player.x;
    const y = this.player.y - 6;
    const spacing = this.limits.noteSpacing;
    for (const { note } of this.notes.values()) {
      if ((note.x - x) ** 2 + (note.y - y) ** 2 < spacing * spacing) {
        this.ui.toast("There's already a note here. Move a little and try again.");
        return;
      }
    }
    this.ui.openComposer({
      maxLength: this.limits.maxNoteLength,
      ideasEnabled: Boolean(this.limits.ideas),
      onSubmit: (text) => this.net.send({ t: 'note', text }),
    });
  }

  refreshHud() {
    this.ui.setStats({
      online: this.remotes.size + 1,
      notes: this.notes.size,
      ping: this.net.rtt,
      server: this.server,
    });
  }

  // ---------------------------------------------------------------- frame update

  update(time, delta) {
    const dt = Math.min(delta, 50) / 1000;
    this.updatePlayer(time, dt);
    this.updateRemotes(time, dt);
    this.updateNearNote();

    this.sendClock += delta;
    if (this.sendClock >= SEND_INTERVAL_MS) {
      this.sendClock = 0;
      this.sendMove();
    }
  }

  updatePlayer(time, dt) {
    const p = this.player;
    const body = p.body;
    const k = this.keys;
    const t = this.ui.touch;
    const active = !this.ui.isModalOpen();
    this.input.keyboard.enabled = active;
    if (!active) this.input.keyboard.resetKeys();

    const left = active && (k.left.isDown || k.a.isDown || t.left);
    const right = active && (k.right.isDown || k.d.isDown || t.right);
    const jumpHeld = active && (k.up.isDown || k.w.isDown || k.space.isDown || t.jump);
    const jumpPressed = active && (Phaser.Input.Keyboard.JustDown(k.up) || Phaser.Input.Keyboard.JustDown(k.w)
      || Phaser.Input.Keyboard.JustDown(k.space) || (t.jump && !this.touchJumpWasDown));
    this.touchJumpWasDown = t.jump;
    const down = active && (k.down.isDown || k.s.isDown || t.down);

    const dir = (right ? 1 : 0) - (left ? 1 : 0);
    const onGround = body.blocked.down || body.touching.down;
    const accel = onGround ? 16 : 9;
    body.setVelocityX(body.velocity.x + (dir * RUN_SPEED - body.velocity.x) * Math.min(1, accel * dt));
    if (Math.abs(body.velocity.x) < 4) body.setVelocityX(0);

    this.coyote = onGround ? COYOTE_TIME : this.coyote - dt;
    this.jumpBuffer = jumpPressed ? JUMP_BUFFER : this.jumpBuffer - dt;
    if (this.jumpBuffer > 0 && this.coyote > 0) {
      body.setVelocityY(-JUMP_SPEED);
      this.coyote = 0;
      this.jumpBuffer = 0;
    }
    // let go early for a shorter hop
    if (!jumpHeld && body.velocity.y < -220) body.setVelocityY(-220);
    // drop through a ledge
    if (down && onGround && body.touching.down) this.dropUntil = time + 220;

    if (dir !== 0) p.setFlipX(dir < 0);
    let anim;
    if (onGround) anim = Math.abs(body.velocity.x) > 30 ? 'run' : 'idle';
    else anim = body.velocity.y < 0 ? 'jump' : 'fall';
    this.myAnim = anim;
    p.setTexture(textureFor(anim, time));
    this.myLabel.setPosition(p.x, p.y - 22);
  }

  updateRemotes(time, dt) {
    const blend = Math.min(1, dt * 12);
    for (const r of this.remotes.values()) {
      // extrapolate a little from the last known velocity, then ease toward it
      const ahead = Math.min((time - r.updatedAt) / 1000, 0.1);
      const tx = r.tx + r.vx * ahead;
      const ty = r.ty + r.vy * ahead;
      const s = r.sprite;
      if (Math.abs(tx - s.x) > 400 || Math.abs(ty - s.y) > 400) s.setPosition(tx, ty);
      else s.setPosition(s.x + (tx - s.x) * blend, s.y + (ty - s.y) * blend);
      s.setFlipX(r.f < 0);
      s.setTexture(textureFor(r.a, time));
      r.label.setPosition(s.x, s.y - 22);
    }
  }

  updateNearNote() {
    const px = this.player.x;
    const py = this.player.y;
    let best = null;
    let bestDist = READ_DISTANCE * READ_DISTANCE;
    for (const view of this.notes.values()) {
      const d = (view.note.x - px) ** 2 + (view.note.y - py) ** 2;
      if (d < bestDist) {
        best = view;
        bestDist = d;
      }
    }
    if (best !== this.nearNote) {
      this.nearNote?.paper.setScale(1);
      best?.paper.setScale(1.2);
      this.nearNote = best;
      this.ui.readHint(Boolean(best));
    }
  }

  sendMove() {
    const p = this.player;
    const state = {
      x: Math.round(p.x * 10) / 10,
      y: Math.round(p.y * 10) / 10,
      vx: Math.round(p.body.velocity.x),
      vy: Math.round(p.body.velocity.y),
      f: p.flipX ? -1 : 1,
      a: this.myAnim || 'idle',
    };
    const last = this.lastSent;
    if (
      last &&
      Math.abs(last.x - state.x) < 0.5 &&
      Math.abs(last.y - state.y) < 0.5 &&
      last.f === state.f &&
      last.a === state.a
    ) {
      return;
    }
    this.lastSent = state;
    this.net.send({ t: 'move', ...state });
  }
}

function textureFor(anim, time) {
  switch (anim) {
    case 'run':
      return Math.floor(time / 110) % 2 === 0 ? 'env_run1' : 'env_run2';
    case 'jump':
      return 'env_jump';
    case 'fall':
      return 'env_fall';
    default:
      return 'env_idle';
  }
}
