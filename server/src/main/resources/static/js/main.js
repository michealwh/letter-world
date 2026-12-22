import { Net } from './net.js';
import { UI } from './ui.js';
import { startGame } from './game.js';

const ui = new UI();
let game = null;
let scene = null;
let pending = []; // events that arrive while the game scene is still starting

const net = new Net({
  onWelcome(msg) {
    if (!game) {
      ui.hideJoin();
      game = startGame({
        net,
        ui,
        welcome: msg,
        onReady(s) {
          scene = s;
          for (const m of pending) scene.handle(m);
          pending = [];
        },
      });
    } else if (scene) {
      scene.applyWelcome(msg);
    }
  },

  onMessage(msg) {
    if (scene) scene.handle(msg);
    else pending.push(msg);
  },

  onError(msg) {
    if (!net.everWelcomed) {
      // still on the join screen
      net.stop();
      ui.joinError(msg.message);
      return;
    }
    if (msg.code === 'username_taken') {
      // After a reconnect our old session may not be cleaned up yet; try again shortly.
      net.retrySoon();
      return;
    }
    if (scene) scene.handleError(msg);
    else ui.toast(msg.message);
  },

  onStatus(state) {
    ui.setStatus(state);
    if (state === 'connecting' && net.attempt > 0) {
      ui.joinNotice("Can't reach the server. Still trying…");
    }
  },
});

ui.onJoin(async (name) => {
  await document.fonts.ready; // so in-game name labels render in the right font
  net.connect(name, () => (scene ? scene.currentPosition() : null));
});
