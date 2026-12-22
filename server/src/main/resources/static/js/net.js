// WebSocket connection to the game server, with automatic reconnect.
// Any replica can take the connection; Redis keeps them all in sync.

const PING_INTERVAL_MS = 5000;

export class Net {
  /**
   * @param {object} handlers
   *   onWelcome(msg)   joined (also called again after every reconnect)
   *   onMessage(msg)   any game event after the welcome
   *   onError(msg)     {code, message} from the server
   *   onStatus(state)  'connecting' | 'online' | 'reconnecting'
   */
  constructor(handlers) {
    this.h = handlers;
    this.ws = null;
    this.username = null;
    this.getPosition = () => null;
    this.wantOpen = false;
    this.welcomed = false;
    this.everWelcomed = false;
    this.queue = [];
    this.attempt = 0;
    this.rtt = null;
    this.pingTimer = null;
    this.retryTimer = null;
  }

  connect(username, getPosition) {
    this.username = username;
    if (getPosition) this.getPosition = getPosition;
    this.wantOpen = true;
    this.open();
  }

  stop() {
    this.wantOpen = false;
    clearTimeout(this.retryTimer);
    if (this.ws) this.ws.close();
  }

  /** Drops the current connection and tries again shortly (e.g. name still held by a stale session). */
  retrySoon() {
    if (this.ws) this.ws.close();
  }

  send(msg) {
    if (this.ws && this.ws.readyState === WebSocket.OPEN && this.welcomed) {
      this.ws.send(JSON.stringify(msg));
    }
  }

  open() {
    clearTimeout(this.retryTimer);
    const scheme = location.protocol === 'https:' ? 'wss' : 'ws';
    const ws = new WebSocket(`${scheme}://${location.host}/ws`);
    this.ws = ws;
    this.welcomed = false;
    this.queue = [];
    this.h.onStatus(this.everWelcomed ? 'reconnecting' : 'connecting');

    ws.onopen = () => {
      const join = { t: 'join', username: this.username };
      const pos = this.getPosition();
      if (pos) Object.assign(join, pos);
      ws.send(JSON.stringify(join));
    };

    ws.onmessage = (event) => {
      let msg;
      try {
        msg = JSON.parse(event.data);
      } catch {
        return;
      }
      switch (msg.t) {
        case 'welcome':
          this.welcomed = true;
          this.everWelcomed = true;
          this.attempt = 0;
          this.h.onStatus('online');
          this.h.onWelcome(msg);
          for (const queued of this.queue) this.h.onMessage(queued);
          this.queue = [];
          this.startPing();
          break;
        case 'error':
          this.h.onError(msg);
          break;
        case 'pong':
          this.rtt = performance.now() - msg.c;
          this.send({ t: 'rtt', ms: Math.round(this.rtt * 10) / 10 });
          break;
        default:
          if (this.welcomed) this.h.onMessage(msg);
          else this.queue.push(msg); // events can arrive just before the welcome
      }
    };

    ws.onclose = () => {
      if (this.ws !== ws) return;
      this.stopPing();
      this.welcomed = false;
      if (!this.wantOpen) return;
      this.h.onStatus(this.everWelcomed ? 'reconnecting' : 'connecting');
      const delay = Math.min(10000, 500 * 2 ** this.attempt) + Math.random() * 400;
      this.attempt++;
      this.retryTimer = setTimeout(() => this.open(), delay);
    };
  }

  startPing() {
    this.stopPing();
    const ping = () => this.send({ t: 'ping', c: performance.now() });
    ping();
    this.pingTimer = setInterval(ping, PING_INTERVAL_MS);
  }

  stopPing() {
    clearInterval(this.pingTimer);
    this.pingTimer = null;
  }
}
