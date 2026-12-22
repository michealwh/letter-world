// Everything drawn in HTML on top of the game: join screen, HUD, note reader,
// note composer, toasts and touch controls.

const $ = (id) => document.getElementById(id);

const DATE_FORMAT = new Intl.DateTimeFormat(undefined, { day: 'numeric', month: 'short', year: 'numeric' });
const STAMP_FORMAT = new Intl.DateTimeFormat(undefined, { day: 'numeric', month: 'short' });

export class UI {
  constructor() {
    this.touch = { left: false, right: false, jump: false, down: false };
    this.isTouch = window.matchMedia('(pointer: coarse)').matches;
    this.onWrite = () => {};
    this.onSuggest = () => {};
    this.ideasTimer = null;
    this.composerSubmit = null;
    this.composerTimer = null;
    this.toastTimer = null;
    this.setupDialogs();
    this.setupTouch();
    $('write-btn').addEventListener('click', (e) => {
      e.currentTarget.blur();
      this.onWrite();
    });
  }

  // ---------------------------------------------------------------- join screen

  onJoin(callback) {
    const form = $('join-form');
    const input = $('username');
    input.value = localStorage.getItem('lw:username') || '';
    input.focus();
    form.addEventListener('submit', (e) => {
      e.preventDefault();
      const name = input.value.trim();
      if (!/^[A-Za-z0-9_-]{3,16}$/.test(name)) {
        this.joinError('Use 3–16 letters, numbers, _ or -.');
        return;
      }
      try {
        localStorage.setItem('lw:username', name);
      } catch {
        /* storage may be unavailable */
      }
      this.joinError('');
      this.joinBusy(true);
      callback(name);
    });
  }

  joinBusy(busy) {
    const button = $('join-btn');
    button.disabled = busy;
    button.textContent = busy ? 'Entering…' : 'Enter Letter World';
  }

  joinError(message) {
    $('join-error').textContent = message;
    if (message) this.joinBusy(false);
  }

  /** A message under the name field that doesn't end the attempt. */
  joinNotice(message) {
    $('join-error').textContent = message;
  }

  hideJoin() {
    $('join').hidden = true;
    $('hud').hidden = false;
    $('write-btn').hidden = false;
    if (this.isTouch) $('touch').hidden = false;
    else $('help').hidden = false;
  }

  // ---------------------------------------------------------------- HUD

  setStats({ online, notes, ping, server }) {
    $('hud-online').textContent = `${online} ${online === 1 ? 'player' : 'players'} online`;
    $('hud-notes').textContent = `${notes} ${notes === 1 ? 'note' : 'notes'} on the wall`;
    $('hud-ping').textContent = ping == null ? '' : `Ping ${Math.round(ping)} ms`;
    $('hud-server').textContent = server ? `Server ${server}` : '';
  }

  setStatus(state) {
    const el = $('status');
    if (state === 'reconnecting') {
      el.textContent = 'Connection lost. Reconnecting…';
      el.hidden = false;
    } else {
      el.hidden = true;
    }
  }

  readHint(visible) {
    const el = $('hint');
    el.textContent = this.isTouch ? 'Tap the note to read it' : 'Press E to read this note';
    el.hidden = !visible;
  }

  toast(message) {
    const el = $('toast');
    el.textContent = message;
    el.classList.add('show');
    clearTimeout(this.toastTimer);
    this.toastTimer = setTimeout(() => el.classList.remove('show'), 3200);
  }

  // ---------------------------------------------------------------- dialogs

  setupDialogs() {
    for (const dialog of [$('reader'), $('composer')]) {
      // click on the backdrop closes
      dialog.addEventListener('click', (e) => {
        if (e.target === dialog) dialog.close();
      });
    }
    $('reader-close').addEventListener('click', () => $('reader').close());
    $('composer-cancel').addEventListener('click', () => $('composer').close());
    $('composer').addEventListener('close', () => this.clearComposerWait());
    $('ideas-btn').addEventListener('click', () => this.requestIdeas());
    
    const text = $('composer-text');
    text.addEventListener('input', () => this.updateCounter());
    text.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' && (e.metaKey || e.ctrlKey)) $('composer-form').requestSubmit();
    });
    $('composer-form').addEventListener('submit', (e) => {
      e.preventDefault();
      const value = text.value.trim();
      if (!value) {
        this.composerError('Write something first.');
        return;
      }
      this.composerError('');
      this.composerBusy(true);
      // If the server never answers, let the player try again.
      this.composerTimer = setTimeout(() => {
        this.composerBusy(false);
        this.composerError('The server did not answer. Try again.');
      }, 6000);
      this.composerSubmit?.(value);
    });
  }

  isModalOpen() {
    return $('reader').open || $('composer').open;
  }

  showNote(note, isMine) {
    $('reader-text').textContent = note.text;
    $('reader-author').textContent = isMine ? `${note.author} (you)` : note.author;
    const date = new Date(note.createdAt);
    $('reader-date').textContent = DATE_FORMAT.format(date);
    $('reader-date').dateTime = date.toISOString();
    $('reader-date-stamp').textContent = `${STAMP_FORMAT.format(date)}\n${date.getFullYear()}`;
    $('reader-number').textContent = `Note #${note.id}`;
    const dialog = $('reader');
    if (!dialog.open) dialog.showModal();
    $('reader-close').focus();
  }

  openComposer({ maxLength, ideasEnabled, onSubmit }) {
    $('ideas').hidden = !ideasEnabled;
    this.resetIdeas();
    const text = $('composer-text');
    text.maxLength = maxLength;
    this.maxLength = maxLength;
    this.composerSubmit = onSubmit;
    this.composerError('');
    this.composerBusy(false);
    this.updateCounter();
    $('composer').showModal();
    text.focus();
  }

  /** The server pinned the note. */
  composerDone() {
    this.clearComposerWait();
    $('composer-text').value = '';
    if ($('composer').open) $('composer').close();
    this.toast('Note pinned to the wall.');
  }

  composerError(message) {
    $('composer-error').textContent = message;
    if (message) {
      this.clearComposerWait();
      this.composerBusy(false);
    }
  }

  isComposerWaiting() {
    return this.composerTimer != null;
  }

  composerBusy(busy) {
    const button = $('composer-submit');
    button.disabled = busy;
    button.textContent = busy ? 'Pinning…' : 'Pin note';
  }

  clearComposerWait() {
    clearTimeout(this.composerTimer);
    this.composerTimer = null;
  }

  updateCounter() {
    const used = [...$('composer-text').value].length;
    const counter = $('composer-count');
    counter.textContent = `${used} / ${this.maxLength || 500}`;
    counter.classList.toggle('near', used > (this.maxLength || 500) * 0.9);
  }

       // ---------------------------------------------------------------- AI note ideas

     requestIdeas() {
       const button = $('ideas-btn');
       button.disabled = true;
       button.textContent = 'Thinking…';
       $('ideas-status').textContent = '';
       $('ideas-list').replaceChildren();
       // If no answer comes back (say the connection dropped), let the player try again.
       clearTimeout(this.ideasTimer);
       this.ideasTimer = setTimeout(() => this.ideasError('No answer from the server. Try again.'), 25000);
       this.onSuggest();
     }

     showIdeas(ideas) {
       this.ideasDone();
       for (const idea of ideas) {
         const button = document.createElement('button');
         button.type = 'button';
         button.textContent = idea; // plain text, never HTML
         button.addEventListener('click', () => {
           const text = $('composer-text');
           text.value = idea;
           this.updateCounter();
           text.focus();
         });
         const item = document.createElement('li');
         item.append(button);
         $('ideas-list').append(item);
       }
       $('ideas-status').textContent = 'Pick one to use it, then edit it however you like.';
     }

     ideasError(message) {
       this.ideasDone();
       $('ideas-status').textContent = message;
     }

     resetIdeas() {
       this.ideasDone();
       $('ideas-status').textContent = '';
       $('ideas-list').replaceChildren();
     }

     ideasDone() {
       clearTimeout(this.ideasTimer);
       const button = $('ideas-btn');
       button.disabled = false;
       button.textContent = 'Suggest ideas';
     }

  // ---------------------------------------------------------------- touch controls

  setupTouch() {
    for (const button of document.querySelectorAll('#touch [data-key]')) {
      const key = button.dataset.key;
      const set = (down) => (e) => {
        e.preventDefault();
        this.touch[key] = down;
        button.classList.toggle('pressed', down);
      };
      button.addEventListener('pointerdown', set(true));
      button.addEventListener('pointerup', set(false));
      button.addEventListener('pointercancel', set(false));
      button.addEventListener('pointerleave', set(false));
    }
  }
}
