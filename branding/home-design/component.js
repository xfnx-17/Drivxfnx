
class Component extends DCLogic {
  constructor(props) {
    super(props);
    this.state = { aa: null, playing: true, li: 1, editing: null, drawer: null };
  }
  songs() {
    return {
      lanes: { title: 'Night Lanes', artist: 'Halden Rye', c: ['#FF6B2C', '#B8325A'], lines: [
        'Headlights write our names | across the rain',
        'and every mile is something | we explain',
        'the radio hums | the way you used to sing',
        'we chase the dawn | on borrowed everything',
        'Night lanes, night lanes, | carry us home',
        'under the orange glow | we drive alone'
      ] },
      coast: { title: 'Coastline Static', artist: 'Mirela Vance', c: ['#1FA3A3', '#2D4BA8'], lines: [
        'Static on the shoreline, | signal in the foam',
        'every wave a station | calling me back home',
        'turn the dial slower, | let the night come through',
        'somewhere in the hiss | I hear the sound of you'
      ] },
      noart: { title: 'Untitled Drift', artist: 'Low Meridian', c: ['#FF9F0A', '#C2461A'], lines: [] }
    };
  }
  componentDidMount() {
    this.timer = setInterval(() => {
      const sg = this.songs()[this.props.song] || this.songs().lanes;
      const on = (this.props.lyrics ?? true) && sg.lines.length > 0;
      if (this.state.playing && on) this.setState({ li: this.state.li + 1 });
    }, 4000);
  }
  componentWillUnmount() {
    clearInterval(this.timer);
  }
  renderVals() {
    const p = this.props;
    const aa = this.state.aa || p.aa || 'waiting';
    const on = aa === 'connected';
    const compact = p.compact ?? false;
    const night = (p.theme || 'day') === 'night';
    const editing = this.state.editing ?? (p.editing ?? false);
    const drawerOpen = this.state.drawer ?? (p.drawer ?? false);
    const songKey = p.song || 'lanes';
    const sgRaw = this.songs()[songKey] || this.songs().lanes;
    const lyricsOn = (p.lyrics ?? true) && sgRaw.lines.length > 0;
    const navOn = on && (p.nav ?? false);
    const playing = this.state.playing;
    const wifiOn = p.wifi ?? true;

    const t = night ? {
      bg: '#000000', card: '#111214', heroBase: '#111214', grouped: '#1E1F22', sep: 'rgba(255,255,255,0.07)',
      label: '#D8DADF', label2: 'rgba(216,218,223,0.62)', label3: 'rgba(216,218,223,0.30)', track: 'rgba(216,218,223,0.16)',
      accent: 'rgba(255,159,10,0.85)', accentGlow: 'rgba(255,159,10,0.14)', blue: 'rgba(10,132,255,0.85)',
      green: 'rgba(48,209,88,0.85)', indigo: 'rgba(94,92,230,0.85)', gray: 'rgba(142,142,147,0.85)',
      bgArt: 0.2, bgVeil: 'rgba(0,0,0,0.62)', wash: 0.42, warm: ' sepia(0.35)', washScrim: 'rgba(17,18,20,0.66)',
      glassTint: 'rgba(20,21,24,0.74)', glassStrong: 'rgba(18,19,22,0.92)', border: 'rgba(255,255,255,0.06)', spec: 'rgba(255,255,255,0.07)', ring: '#151619',
      shadow: '0 10px 28px rgba(0,0,0,0.45)', select: 'rgba(255,255,255,0.10)',
      btnBg: 'rgba(255,255,255,0.08)', btnBorder: 'rgba(255,255,255,0.08)', cardShadow: '0 8px 22px rgba(0,0,0,0.4)'
    } : {
      bg: '#0B0C0E', card: 'rgba(22,24,27,0.84)', heroBase: 'rgba(20,22,25,0.6)', grouped: 'rgba(255,255,255,0.10)', sep: 'rgba(255,255,255,0.12)',
      label: '#FFFFFF', label2: 'rgba(235,235,245,0.78)', label3: 'rgba(235,235,245,0.32)', track: 'rgba(235,235,245,0.2)',
      accent: '#FF9F0A', accentGlow: 'rgba(255,159,10,0.3)', blue: '#0A84FF',
      green: '#30D158', indigo: '#5E5CE6', gray: '#8E8E93',
      bgArt: 0.9, bgVeil: 'rgba(11,12,14,0.5)', wash: 0.7, warm: '', washScrim: 'rgba(20,22,25,0.5)',
      glassTint: 'rgba(62,65,72,0.38)', glassStrong: 'rgba(52,54,60,0.78)', border: 'rgba(255,255,255,0.16)', spec: 'rgba(255,255,255,0.2)', ring: '#3A3B40',
      shadow: '0 8px 24px rgba(0,0,0,0.16)', select: 'rgba(255,255,255,0.16)',
      btnBg: 'rgba(255,255,255,0.12)', btnBorder: 'rgba(255,255,255,0.16)', cardShadow: '0 8px 24px rgba(0,0,0,0.22)'
    };
    const glassOf = (tint) => 'background: ' + tint + '; backdrop-filter: blur(32px) saturate(140%); border: 1px solid ' + t.border + '; box-shadow: inset 0 1px 0 ' + t.spec + ', ' + t.shadow + ';';

    const N = { w: 1280, h: 720, pad: 24, gap: 16, blurBg: 90, blurArt: 64, rail: 96, railGap: 6, railBtn: 72, logoH: 44, rlabel: 14, ico: 26,
      band: 80, clockGap: 16, clock: 54, clockRule: 40, greet: 18, date: 15, pillH: 64, pillP: 24, wGap: 16, wIco: 28, temp: 20, cap: 13, fcGap: 12, fcW: 44, fcI: 22, fcV: 15, stGap: 16, stIco: 24, doneH: 48,
      side: 272, hp: 32, colGap: 40, leftW: 216, art: 200, tGap: 24, cGap: 24, scrubGap: 20, ctlGap: 12, title: 28, artist: 17, btn: 60, play: 72, cIco: 24, pIco: 30,
      lyric: 34, ctx: 22, ctxLH: 28, lyrGap: 12, body: 17,
      cp: 24, gauge: 136, gaugeGap: 16, spd: 40, statGap: 10, stat: 20, turn: 60, dist: 40, head: 17,
      aa: 80, aaPl: 16, aaPr: 16, aaIco: 48, aaTitle: 18,
      drawerX: 128, drawerW: 360, qRow: 72 };
    const C = { w: 1024, h: 600, pad: 16, gap: 16, blurBg: 80, blurArt: 52, rail: 96, railGap: 6, railBtn: 64, logoH: 32, rlabel: 14, ico: 24,
      band: 64, clockGap: 12, clock: 44, clockRule: 32, greet: 16, date: 13, pillH: 56, pillP: 16, wGap: 12, wIco: 24, temp: 17, cap: 12, fcGap: 8, fcW: 38, fcI: 18, fcV: 13, stGap: 12, stIco: 20, doneH: 44,
      side: 216, hp: 24, colGap: 24, leftW: 200, art: 172, tGap: 16, cGap: 16, scrubGap: 12, ctlGap: 8, title: 22, artist: 15, btn: 60, play: 64, cIco: 22, pIco: 26,
      lyric: 26, ctx: 20, ctxLH: 26, lyrGap: 8, body: 15,
      cp: 20, gauge: 104, gaugeGap: 12, spd: 32, statGap: 8, stat: 17, turn: 52, dist: 32, head: 15,
      aa: 72, aaPl: 12, aaPr: 12, aaIco: 44, aaTitle: 16,
      drawerX: 120, drawerW: 328, qRow: 68 };
    const s = compact ? C : N;

    const lines = sgRaw.lines;
    const n = lines.length || 1;
    const li = this.state.li;
    const at = (k) => lines[((k % n) + n) % n] || '';

    const ticks = [];
    for (let i = 0; i <= 10; i++) {
      const a = (135 + i * 27) * Math.PI / 180;
      const r1 = 38, r2 = i % 5 === 0 ? 33 : 35;
      ticks.push({ x1: +(60 + r1 * Math.cos(a)).toFixed(2), y1: +(60 + r1 * Math.sin(a)).toFixed(2), x2: +(60 + r2 * Math.cos(a)).toFixed(2), y2: +(60 + r2 * Math.sin(a)).toFixed(2) });
    }
    const speedVal = navOn ? 62 : 0;
    const arc = 235.6 * Math.min(speedVal / 200, 1);

    const copy = {
      waiting: ['Waiting for phone', 'Plug in by USB or turn on wireless on your phone'],
      connecting: ['Connecting…', 'Aisha’s phone · keep it unlocked'],
      connected: ['Connected — tap to open', 'Aisha’s phone']
    }[aa] || ['Waiting for phone', ''];

    const chipIdle = 'border: 1.5px solid ' + t.label3 + '; color: ' + t.label2 + ';';
    const chipActive = 'border: 1.5px solid ' + t.label2 + '; color: ' + t.label + '; background: ' + t.select + ';';
    const chipDone = 'border: 1.5px solid transparent; color: ' + t.label2 + '; background: ' + t.btnBg + ';';
    const chipHidden = 'display: none;';

    const fc = night
      ? [{ t: '22:00', v: '27°', moon: true }, { t: '23:00', v: '26°', cloud: true }, { t: '00:00', v: '25°', rain: true }]
      : [{ t: '15:00', v: '32°', sun: true }, { t: '16:00', v: '30°', cloud: true }, { t: '17:00', v: '27°', rain: true }];

    const tg = (label, sub, onState, icon) => ({
      label: label, sub: sub, on: onState ? 'true' : 'false', moon: icon === 'moon', wifi: icon === 'wifi', bt: icon === 'bt',
      chip: 'background: ' + (icon === 'moon' ? t.indigo : t.blue) + ';',
      track: onState ? 'background: ' + t.accent + ';' : 'background: rgba(120,120,128,0.36);',
      knob: onState ? 'left: 22px;' : 'left: 2px;'
    });
    const bright = night ? 35 : 80;

    return {
      s: s, t: t,
      themeCls: night ? 'night' : 'day',
      day: !night, night: night,
      glass: glassOf(t.glassTint),
      glassStrong: glassOf(t.glassStrong),
      cardEdge: 'backdrop-filter: blur(32px) saturate(140%); box-shadow: inset 0 1px 0 ' + t.spec + ', inset 0 0 0 1px ' + t.border + ', ' + t.cardShadow + ';',
      softBtn: 'border: 1px solid ' + t.btnBorder + '; background: ' + t.btnBg + '; color: ' + t.label + '; box-shadow: inset 0 1px 0 ' + t.spec + '; backdrop-filter: blur(20px);',
      rbStyle: 'background: transparent; color: ' + t.label2 + ';' + (editing ? ' background: ' + t.btnBg + '; color: ' + t.label + ';' : ''),
      rbActive: 'background: ' + t.select + '; color: ' + t.label + ';',
      addStyle: editing ? 'border: 1.5px dashed ' + t.accent + '; color: ' + t.label + ';' : 'border: 1.5px dashed ' + t.label3 + '; color: ' + t.label2 + ';',
      wig: editing ? 'wig' : '',
      editing: editing, notEditing: !editing,
      clock: night ? '21:08' : '14:24',
      greeting: night ? 'Good evening' : 'Good afternoon',
      tempNow: night ? '27°' : '31°',
      fc: fc,
      btLabel: on ? 'Bluetooth connected to phone' : 'Bluetooth on',
      st: { wifi: wifiOn ? t.label : t.label3, bt: t.label, net: t.label, gps: t.label },
      wifiLabel: wifiOn ? 'Wi-Fi connected' : 'Wi-Fi off',
      sg: { title: sgRaw.title, artist: sgRaw.artist, c0: sgRaw.c[0], c1: sgRaw.c[1], isLanes: songKey === 'lanes', isCoast: songKey === 'coast', isNone: songKey === 'noart' },
      source: on ? 'From phone' : 'Bluetooth music',
      hasLyrics: lyricsOn, noLyrics: !lyricsOn,
      lyricPrev: at(li - 1).replace(' | ', ' '), lyricNow: at(li).replace(' | ', '\n'), lyricNext: at(li + 1).replace(' | ', ' '),
      animCls: li % 2 ? 'kA' : 'kB',
      pausedCls: playing ? '' : 'paused',
      playing: playing, paused: !playing,
      playLabel: playing ? 'Pause' : 'Play',
      navOn: navOn, notNav: !navOn,
      driving: navOn, parked: !navOn,
      speed: String(speedVal),
      ticks: ticks,
      gaugeDash: arc.toFixed(1) + ' 314.2',
      tripTime: navOn ? '0:42' : '—',
      tripDist: navOn ? '38.4 km' : '—',
      tripColor: navOn ? t.label : t.label3,
      eta: 'Arrive 21:24 · 12 km',
      upCoast: songKey !== 'coast', upLanes: songKey === 'coast',
      upTitle: songKey === 'coast' ? 'Night Lanes' : 'Coastline Static',
      upArtist: songKey === 'coast' ? 'Halden Rye' : 'Mirela Vance',
      on: on, off: !on,
      isWaiting: aa === 'waiting', isConnecting: aa === 'connecting',
      aaTitle: copy[0], aaSub: copy[1],
      aaCard: glassOf(t.glassTint),
      aaTile: on ? 'background: ' + t.select + '; color: ' + t.label + ';' : aa === 'connecting' ? 'background: ' + t.btnBg + '; color: ' + t.label + ';' : 'background: ' + t.btnBg + '; color: ' + t.label2 + ';',
      usbChip: aa === 'waiting' ? chipIdle : chipHidden,
      wlChip: aa === 'waiting' ? chipIdle : aa === 'connecting' ? chipActive : chipDone,
      drawerOpen: drawerOpen, noDrawer: !drawerOpen,
      toggles: [tg('Night mode', night ? 'On · softer glow' : 'Off', night, 'moon'), tg('Wi-Fi', 'Home-5G', true, 'wifi'), tg('Bluetooth', on ? 'Aisha’s phone' : 'On', true, 'bt')],
      bright: bright, brightPct: bright + '%',
      onPlay: () => this.setState({ playing: !this.state.playing }),
      onAA: () => this.setState({ aa: { waiting: 'connecting', connecting: 'connected', connected: 'waiting' }[aa] }),
      onDone: () => this.setState({ editing: false }),
      onDrawer: () => this.setState({ drawer: !drawerOpen }),
      onSheetDown: (e) => { this.sx = e.clientX; },
      onSheetUp: (e) => { if (this.sx != null && e.clientX - this.sx < -60) this.setState({ drawer: false }); this.sx = null; }
    };
  }
}
