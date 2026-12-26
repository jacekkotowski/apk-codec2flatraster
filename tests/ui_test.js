// Renders assets/index.html with a stand-in bridge in three states and reports script errors.
// Usage: node ui_test.js <path to index.html> <folder for screenshots>. Needs Playwright with Chromium.
const { chromium } = require('playwright');
(async () => {
  const b = await chromium.launch();
  const errors = [];
  for (const [name, w, h, stub] of [['idle', 412, 500, null], ['rec', 412, 500, 'rec'], ['land', 480, 380, 'list']]) {
    const p = await b.newPage({ viewport: { width: w, height: h }, deviceScaleFactor: 1 });
    p.on('pageerror', e => errors.push(name + ': ' + e.message));
    p.on('console', m => { if (m.type() === 'error') errors.push(name + ': ' + m.text()); });
    await p.addInitScript((stub) => {
      if (!stub) return;
      const files = [{name:'2026-11-11_01-40-00.frv',size:18200,time:2,ms:-0,codec:''},{name:'2026-11-10_18-02-11.frv',size:25600,time:1,ms:31000,codec:'AV1'}];
      window.Android = { calls: [],
        status: () => JSON.stringify(stub === 'rec' ? {rec:true,camera:true,avail:'0,2',w:240,h:320,ms:83000,bytes:18200,frames:166,vbps:4870,abps:1296,level:0.9,overload:false,encoder:'AV1 240x320, asked 5 kbps (c2.android.av1.encoder)'} : {camera:true,avail:'0,2',w:320,h:240,play:'2026-11-10_18-02-11.frv',pos:12000,dur:31000,notice:'Saved to Movies/FlatRaster/x.mp4'}),
        list: () => JSON.stringify(stub === 'rec' ? files : files.slice(1)),
        voiceModes: () => '["best","balanced","small","smallest"]',
        config: (j) => window.Android.calls.push(j), newPalette(){}, startRec(){}, stopRec(){}, play(){}, stopPlay(){}, mp4(){}, remove(){}, rename(){return true}, share(){} };
    }, stub);
    await p.goto('file://' + process.argv[2]); await p.evaluate(() => document.querySelectorAll('.grp').forEach(g => { g.open = true }));
    await p.waitForTimeout(700);
    const info = await p.evaluate(() => ({
      overflowX: document.documentElement.scrollWidth > innerWidth,
      rec: document.getElementById('recb').textContent, rate: document.getElementById('rate').textContent,
      hevcDisabled: document.querySelector('#codec option[value="1"]').disabled, sizeDisabled: document.getElementById('size').disabled,
      voice: document.getElementById('voice').value, items: document.querySelectorAll('.item').length,
      buttons: [...document.querySelectorAll('.item button')].map(b => b.textContent + (b.disabled ? '(off)' : '')).join(','),
      cfg: window.Android && window.Android.calls ? window.Android.calls[0] : null, msg: document.getElementById('msg').textContent }));
    console.log(name, JSON.stringify(info));
    await p.screenshot({ path: process.argv[3] + '/ui_' + name + '.png' });
    await p.close();
  }
  // Rename and Delete must work without the browser's prompt/confirm boxes (a WebView does not show them).
  {
    const p = await b.newPage({ viewport: { width: 412, height: 700 } });
    p.on('pageerror', e => errors.push('edit: ' + e.message));
    p.on('dialog', d => { errors.push('edit: a browser dialog was opened: ' + d.type()); d.dismiss(); });
    await p.addInitScript(() => {
      window.calls = [];
      window.Android = { status: () => '{"camera":true,"avail":"0"}', list: () => '[{"name":"a.frv","size":100,"time":1,"ms":1000,"codec":"AV1"}]',
        voiceModes: () => '["best","balanced","small","smallest"]', config(){}, newPalette(){}, startRec(){}, stopRec(){}, play(){}, stopPlay(){}, mp4(){}, share(){},
        remove: (n) => { window.calls.push('remove:' + n) }, rename: (n, to) => { window.calls.push('rename:' + n + '>' + to); return to !== 'bad' } };
    });
    await p.goto('file://' + process.argv[2]); await p.evaluate(() => document.querySelectorAll('.grp').forEach(g => { g.open = true }));
    await p.waitForTimeout(500);
    await p.click('.item >> text=More'); await p.waitForTimeout(400);
    await p.click('.item >> text=Rename'); await p.fill('.item input', 'bad'); await p.click('text=Save name'); await p.waitForTimeout(400);
    const refused = await p.evaluate(() => document.getElementById('msg').textContent);
    await p.fill('.item input', 'holiday'); await p.press('.item input', 'Enter'); await p.waitForTimeout(400);
    await p.click('.item >> text=Delete'); await p.click('.item >> text=Cancel'); await p.waitForTimeout(400);
    await p.click('.item >> text=Delete'); await p.click('.item >> text=Yes, delete forever'); await p.waitForTimeout(400);
    const calls = await p.evaluate(() => window.calls.join(' '));
    const want = 'rename:a.frv>bad rename:a.frv>holiday remove:a.frv';
    console.log('edit', JSON.stringify({ calls, refused }));
    if (calls !== want) errors.push('edit: expected "' + want + '", got "' + calls + '"');
    if (!refused) errors.push('edit: a refused name showed no message');
    await p.screenshot({ path: process.argv[3] + '/ui_edit.png' });
    await p.close();
  }
  // 0.16: camera frames are joined and the picture is shown smooth by default; both settings reach the app; the status line says what was joined.
  {
    const p = await b.newPage({ viewport: { width: 412, height: 700 } });
    p.on('pageerror', e => errors.push('picture: ' + e.message));
    await p.addInitScript(() => {
      window.calls = [];
      window.Android = { status: () => '{"camera":true,"avail":"0","w":160,"h":120,"joined":6,"joinBase":2,"roundOff":true}', list: () => '[]', voiceModes: () => '["best","balanced","small","smallest"]',
        config: (j) => window.calls.push(j), newPalette(){}, startRec(){}, stopRec(){}, play(){}, stopPlay(){}, mp4(){}, share(){}, remove(){}, rename(){ return true } };
    });
    await p.goto('file://' + process.argv[2]); await p.evaluate(() => document.querySelectorAll('.grp').forEach(g => { g.open = true }));
    await p.waitForTimeout(700);
    await p.selectOption('#join', '0'); await p.selectOption('#view', '0'); await p.selectOption('#fhold', '1'); await p.selectOption('#fbox', '150');
    const r = await p.evaluate(() => ({ first: JSON.parse(window.calls.length ? window.calls[0] : '{}'), last: JSON.parse(window.calls[window.calls.length - 1] || '{}'),
      rate: document.getElementById('rate').textContent, round: document.getElementById('round').options[1].textContent }));
    console.log('picture', JSON.stringify({ rate: r.rate, round: r.round, join: r.last.join, view: r.last.view, hold: r.last.fhold, fbox: r.last.fbox }));
    if (r.last.fhold !== true || r.last.fbox !== 150) errors.push('picture: Hold face still and Face box did not reach the app: ' + JSON.stringify({ hold: r.last.fhold, fbox: r.last.fbox }));
    if (r.last.join !== false || r.last.view !== false) errors.push('picture: switching Camera frames and Picture on screen off did not reach the app');
    if (!/7 camera frames joined/.test(r.rate) || !/sharper earlier/.test(r.rate)) errors.push('picture: the status line does not say what was joined: ' + r.rate);
    if (!/not at this size/.test(r.round)) errors.push('picture: Borders does not say that rounding is left out at 160 x 120');
    await p.close();
  }
  {
    const p = await b.newPage({ viewport: { width: 412, height: 700 } });
    await p.addInitScript(() => { window.calls = []; window.Android = { status: () => '{"camera":true,"avail":"0"}', list: () => '[]', voiceModes: () => '["best","balanced","small","smallest"]',
      config: (j) => window.calls.push(j), newPalette(){}, startRec(){}, stopRec(){}, play(){}, stopPlay(){}, mp4(){}, share(){}, remove(){}, rename(){ return true } }; });
    await p.goto('file://' + process.argv[2]); await p.evaluate(() => document.querySelectorAll('.grp').forEach(g => { g.open = true }));
    await p.waitForTimeout(500);
    await p.selectOption('#fps', '1');
    const c = await p.evaluate(() => JSON.parse(window.calls[window.calls.length - 1] || '{}'));
    if (c.join !== true || c.view !== true) errors.push('picture: Camera frames and Picture on screen are not on by default: ' + JSON.stringify({ join: c.join, view: c.view }));
    if (c.fhold !== false || c.fbox !== 400) errors.push('picture: Hold face still is not off, or Face box is not Head, by default: ' + JSON.stringify({ hold: c.fhold, fbox: c.fbox }));
    await p.close();
  }
  // Self-test panel: the button opens it, its buttons call the bridge, the report shows, SHARE waits for a finished report.
  {
    const p = await b.newPage({ viewport: { width: 412, height: 700 } });
    p.on('pageerror', e => errors.push('selftest: ' + e.message));
    await p.addInitScript(() => {
      window.calls = []; window.T = { on: false, done: false, step: '', text: '' };
      window.Android = { status: () => '{"camera":true,"avail":"0"}', list: () => '[]', voiceModes: () => '["best","balanced","small","smallest"]', config(){}, newPalette(){},
        startRec(){}, stopRec(){}, play(){}, stopPlay(){}, mp4(){}, share(){}, remove(){}, rename(){ return true },
        testState: () => JSON.stringify(window.T), hasCrash: () => !!window.K, copyCrash(){ window.calls.push("crash") }, testRun(){ window.calls.push('run') }, testClip(){ window.calls.push('clip') }, testStop(){ window.calls.push('stop') }, testShare(){ window.calls.push('share') }, testCopy(){ window.calls.push('copy') } };
    });
    await p.goto('file://' + process.argv[2]); await p.evaluate(() => document.querySelectorAll('.grp').forEach(g => { g.open = true }));
    await p.waitForTimeout(500);
    const hidden0 = await p.evaluate(() => document.getElementById('tp').hidden);
    await p.click('#tst'); await p.click('#trun'); await p.click('#tclip');
    await p.evaluate(() => { window.T = { on: true, done: false, step: 'Video encoders', text: 'Self-test\\nPhone: X' } }); await p.waitForTimeout(1300);
    const running = await p.evaluate(() => [document.getElementById('trun').hidden, document.getElementById('tstop').hidden, document.getElementById('trep').textContent.includes('Video encoders')].join());
    await p.evaluate(() => { window.T = { on: false, done: true, step: '', text: 'Self-test\\nEnd of report.' } }); await p.waitForTimeout(1300);
    const shareOn = await p.evaluate(() => !document.getElementById('tshare').disabled);
    await p.click('#tcopy'); await p.click('#tshare');
    const calls = await p.evaluate(() => window.calls.join(' '));
    console.log('selftest', JSON.stringify({ hidden0, running, shareOn, calls }));
    if (!hidden0 || running !== 'true,false,true' || !shareOn || calls !== 'run clip copy share') errors.push('selftest panel: ' + JSON.stringify({ hidden0, running, shareOn, calls }));
    const crash0 = await p.evaluate(() => document.getElementById('tcrash').hidden); await p.evaluate(() => { window.K = 1 }); await p.waitForTimeout(3300);   // 0.57: only there when there is a report
    await p.click('#tcrash'); const crashed = await p.evaluate(() => window.calls.join(' ').endsWith('crash')); console.log('crash report button', crash0, crashed);
    if (!crash0 || !crashed) errors.push('crash report button: ' + crash0 + ' ' + crashed);
    if (await p.evaluate(() => document.documentElement.scrollWidth > innerWidth)) errors.push('selftest: sticks out sideways');
    await p.screenshot({ path: process.argv[3] + '/ui_selftest.png' });
    await p.close();
  }
  // Voice: DRED levels, default small, and a Codec 2 mode stored by 0.12 falls back to small.
  for (const stored of [null, '1200', 'smallest']) {
    const p = await b.newPage({ viewport: { width: 412, height: 700 } });
    p.on('pageerror', e => errors.push('voice: ' + e.message));
    await p.addInitScript((st) => {
      window.calls = [];
      if (st) localStorage.setItem('set', JSON.stringify({ voice: st }));
      window.Android = { status: () => '{"camera":true,"avail":"0"}', list: () => '[]', voiceModes: () => '["best","balanced","small","smallest"]',
        config: (c) => window.calls.push(JSON.parse(c).voice), newPalette(){}, startRec(){}, stopRec(){}, play(){}, stopPlay(){}, mp4(){}, share(){}, remove(){}, rename(){ return true } };
    }, stored);
    await p.goto('file://' + process.argv[2]); await p.evaluate(() => document.querySelectorAll('.grp').forEach(g => { g.open = true })); await p.waitForTimeout(300);
    const v = await p.evaluate(() => ({ value: document.getElementById('voice').value, text: document.getElementById('voice').selectedOptions[0].textContent, n: document.getElementById('voice').options.length }));
    const want = stored === 'smallest' ? 'smallest' : 'small';
    console.log('voice', stored, JSON.stringify(v));
    if (v.value !== want || v.n !== 4 || !v.text.startsWith('DRED ' + want)) errors.push('voice: stored ' + stored + ' gave ' + JSON.stringify(v));
    await p.close();
  }
  // Sound settings: Codec2 Recorder's defaults go to the app, fixed ones lock while recording, live ones don't.
  {
    const p = await b.newPage({ viewport: { width: 393, height: 1400 } });
    p.on('pageerror', e => errors.push('sound: ' + e.message));
    await p.addInitScript(() => {
      window.cfg = []; window.calls = []; window.recNow = false;
      window.Android = { status: () => JSON.stringify({camera:true,avail:'0',rec:window.recNow,ms:5000,bytes:900,vbps:3000,abps:600,level:.5,gain:4,vad:.4,routed:'Phone microphone #7',sampling:false,hasNoise:true,encoder:'AV1'}),
        list: () => '[]', voiceModes: () => '["best","balanced","small","smallest"]', microphones: () => '[{"id":7,"name":"Phone microphone #7"},{"id":9,"name":"USB #9"}]',
        config: (c) => window.cfg.push(JSON.parse(c)), sampleNoise: () => window.calls.push('sample'), clearNoise: () => window.calls.push('clear'),
        newPalette(){}, startRec(){}, stopRec(){}, play(){}, stopPlay(){}, mp4(){}, share(){}, remove(){}, rename(){ return true } };
    });
    await p.goto('file://' + process.argv[2]); await p.evaluate(() => document.querySelectorAll('.grp').forEach(g => { g.open = true })); await p.waitForTimeout(400);
    const c = await p.evaluate(() => window.cfg[window.cfg.length - 1]);
    const want = {mic:0,src:6,auto:true,rl:12,dn:true,st:0.18,rm:180,cp:3,ng:12,cl:6,tb:1,sens:5,hold:1};
    const bad = Object.keys(want).filter(k => c[k] !== want[k]);
    console.log('sound defaults', JSON.stringify(c));
    if (bad.length) errors.push('sound: defaults differ from Codec2 Recorder: ' + bad.join(','));
    const mics = await p.$$eval('#mic option', o => o.map(x => x.textContent).join('|'));
    if (mics !== 'Automatic|Phone microphone #7|USB #9') errors.push('sound: microphone list ' + mics);
    await p.selectOption('#rl', '18'); await p.selectOption('#mic', '9'); await p.selectOption('#skip', '1'); await p.selectOption('#sens', '8');
    const c2 = await p.evaluate(() => window.cfg[window.cfg.length - 1]);
    if (c2.auto !== false || c2.rl !== 18 || c2.mic !== 9 || c2.sens !== 8) errors.push('sound: changes not sent ' + JSON.stringify(c2));
    await p.click('#samp'); await p.click('#nclr');
    if ((await p.evaluate(() => window.calls.join(','))) !== 'sample,clear') errors.push('sound: noise buttons');
    await p.evaluate(() => { window.recNow = true }); await p.waitForTimeout(500);
    const lock = await p.evaluate(() => ['mic','src','dn','st','rm','cp','ng','cl','tb'].filter(id => !document.getElementById(id).disabled).concat(['rl','sens','hold'].filter(id => document.getElementById(id).disabled).map(x => 'live:' + x)));
    if (lock.length) errors.push('sound: wrong lock while recording: ' + lock.join(','));
    const enc = await p.evaluate(() => document.getElementById('enc').textContent);
    if (!enc.includes('gain 12 dB') || !enc.includes('Phone microphone')) errors.push('sound: status line ' + enc);
    await p.screenshot({ path: process.argv[3] + '/ui_sound.png', fullPage: true });
    await p.close();
  }
  // 0.39: settings in foldable groups (folded at first, the title row says what is set, settings that do nothing now are hidden), and several
  // recordings chosen and deleted at once after one question on the page; the recording being made can't be chosen.
  {
    const p = await b.newPage({ viewport: { width: 400, height: 860 } });
    p.on('pageerror', e => errors.push('groups: ' + e.message));
    p.on('dialog', d => { errors.push('groups: a browser dialog was opened: ' + d.type()); d.dismiss(); });
    await p.addInitScript(() => {
      let files = [1, 2, 3, 4, 5].map(i => ({ name: 'r' + i + '.frv', ms: 20000, size: 1000 * i, codec: 'Puppet' })); window.removed = []; window.cfg = null; window.recNow = false;
      window.Android = { status: () => JSON.stringify({ camera: true, avail: '0,1,2', w: 320, h: 240, rec: window.recNow, ms: 1000 }), list: () => JSON.stringify(files), voiceModes: () => '["best","balanced","small","smallest"]',
        config: c => { window.cfg = JSON.parse(c) }, newPalette() {}, startRec() {}, stopRec() {}, play() {}, stopPlay() {}, mp4() {}, rename: () => true, share() {}, openFile() { window.opened = (window.opened || 0) + 1 }, saveFile(n) { window.savedAs = n },
        remove: n => { window.removed.push(n); files = files.filter(f => f.name !== n) } };
    });
    await p.goto('file://' + process.argv[2]); await p.waitForTimeout(500);
    const shown = id => p.$eval('#' + id, e => { const l = e.closest('label') || e; return !!l.offsetParent });
    const r = {};
    r.folded = await p.$$eval('.grp', g => g.filter(x => x.open).length);
    r.sum = await p.textContent('#s_rec');
    await p.click('#g_rec > summary'); await p.click('#g_pup > summary'); await p.click('#g_face > summary'); await p.click('#g_save > summary'); await p.click('#g_snd > summary');
    await p.selectOption('#codec', '6'); await p.waitForTimeout(100);
    r.puppet = [await shown('pturn'), await shown('still'), await shown('kbps'), await shown('h_pup'), await shown('g_face'), !!(await p.$('#top #tog'))];
    r.rich = [await shown('plimit'), await shown('pnet'), await p.evaluate(() => window.cfg.plimit), await p.evaluate(() => window.cfg.pnet)];
    await p.selectOption('#pnet', '0'); await p.selectOption('#plimit', '8000'); await p.selectOption('#pdet', '0'); await p.waitForTimeout(100);
    r.few = [await shown('plimit'), await shown('pnet'), await p.evaluate(() => window.cfg.plimit), await p.evaluate(() => window.cfg.pnet)]; await p.selectOption('#pdet', '1');
    await p.selectOption('#codec', '2'); await p.waitForTimeout(100);
    r.av1 = [await shown('pturn'), await shown('still'), await shown('kbps'), await shown('h_pup'), await shown('g_face')];
    r.fbox = [await shown('fbox')]; await p.selectOption('#fhold', '1'); r.fbox.push(await shown('fbox'));
    r.sens = [await shown('sens')]; await p.selectOption('#skip', '1'); r.sens.push(await shown('sens'));
    r.st = [await shown('st')]; await p.selectOption('#dn', '0'); r.st.push(await shown('st'), await shown('noise'));
    r.cfg = await p.evaluate(() => [window.cfg.codec, window.cfg.fhold, window.cfg.skip, window.cfg.dn]);
    await p.reload(); await p.waitForTimeout(500);
    r.kept = await p.$$eval('.grp', g => g.filter(x => x.open).map(x => x.id).join(','));
    r.title = await p.textContent('#stitle');
    // 0.59: a file from outside, and a copy where other apps can pick it
    await p.click('#openb'); await p.evaluate(() => Array.from(document.querySelectorAll('.item')[2].querySelectorAll('button')).find(b => b.textContent === 'More').click()); await p.waitForTimeout(400);
    r.sub = await p.$$eval('.row.sub button', x => x.map(b => b.textContent).join('/')); await p.screenshot({ path: process.argv[3] + '/ui_files.png' }); await p.evaluate(() => Array.from(document.querySelectorAll('.row.sub button')).find(b => b.textContent === 'Save file').click()); r.files = await p.evaluate(() => [window.opened, window.savedAs]);
    await p.evaluate(() => Array.from(document.querySelectorAll('.item')[2].querySelectorAll('button')).find(b => b.textContent === 'Less').click());
    await p.click('#selb'); await p.waitForTimeout(400); r.openHidden = !(await shown('openb'));
    await (await p.$$('.item.pick'))[1].click(); await p.waitForTimeout(400); await (await p.$$('.item.pick'))[3].click(); await p.waitForTimeout(400);
    r.chosen = await p.textContent('#stitle');
    await p.click('#sdel'); await p.waitForTimeout(400); r.q = await p.textContent('#sq');
    await p.click('#sno'); await p.waitForTimeout(400); r.cancelled = await p.evaluate(() => window.removed.length);
    await p.click('#sdel'); await p.waitForTimeout(400); await p.click('#syes'); await p.waitForTimeout(400);
    r.removed = await p.evaluate(() => window.removed.join(',')); r.after = await p.textContent('#stitle');
    await p.evaluate(() => { window.recNow = true }); await p.waitForTimeout(500);
    await p.click('#selb'); await p.waitForTimeout(400); await p.click('#sall'); await p.waitForTimeout(400);
    r.whileRec = [await p.textContent('#stitle'), await p.$$eval('.item.off', x => x.length)];
    await p.click('#sdone'); await p.waitForTimeout(400); r.openOff = await p.$eval('#openb', b => b.disabled);
    r.buttons = await p.$$eval('.item', it => it.map(d => Array.from(d.querySelectorAll('button')).map(x => x.textContent).join('/')).join(' | '));
    console.log('groups', JSON.stringify(r));
    const want = { folded: 0, rich: [true, true, 10000, true], few: [false, false, 8000, false], puppet: [true, false, false, false, false, true], av1: [false, true, true, true, true], fbox: [false, true], sens: [false, true], st: [true, false, false],
      cfg: [2, true, true, false], kept: 'g_rec,g_face,g_pup,g_save,g_snd', chosen: '2 of 5 chosen', q: 'Delete 2 recordings (5.9 kB) forever?', cancelled: 0, sub: 'Send by radio/Save file/Save MP4/Rename/Delete', files: [1, 'r3.frv'], openHidden: true, openOff: true,
      removed: 'r2.frv,r4.frv', after: '3 recordings, 8.8 kB', whileRec: ['2 of 2 chosen', 1] };
    for (const k in want) if (JSON.stringify(r[k]) !== JSON.stringify(want[k])) errors.push('groups: ' + k + ' is ' + JSON.stringify(r[k]) + ', expected ' + JSON.stringify(want[k]));
    if (!/^Best video · 2\/s · 320 wide · 5 kbps/.test(r.sum)) errors.push('groups: Recording summary ' + r.sum);
    if (!/^recording\.\.\.|Play\/Share\/More/.test(r.buttons.split(' | ')[1])) errors.push('groups: per-recording buttons ' + r.buttons);
    await p.screenshot({ path: process.argv[3] + '/ui_groups.png' });
    await p.close();
  }
  // 0.60: a recording by radio: the time on air before, progress while it sends, and receiving
  {
    const p = await b.newPage({ viewport: { width: 412, height: 860 }, deviceScaleFactor: 2 }); p.on('pageerror', e => errors.push('radio: ' + e.message));
    await p.addInitScript(() => { window.radio = undefined; window.did = [];
      window.Android = { status: () => JSON.stringify({ camera: !window.radio, avail: '0,1,2', w: 320, h: 240, radio: window.radio }), list: () => JSON.stringify([{ name: 'hall.frv', ms: 9800, size: 14124, codec: 'Puppet' }, { name: 'long.frv', ms: 99000, size: 140000, codec: 'Puppet' }]), voiceModes: () => '["best","balanced","small","smallest"]',
        config() {}, newPalette() {}, startRec() {}, stopRec() {}, play() {}, stopPlay() {}, mp4() {}, rename: () => true, share() {}, remove() {}, openFile() {}, saveFile() {},
        radioSecs: (n, m, e) => n === 'long.frv' ? -1 : [72, 0, 430, 1900][m] * (1 + e / 100), radioSend: (n, m, e) => window.did.push(['send', n, m, e]), radioReceive: () => window.did.push('receive'), radioTone: () => window.did.push('tone'), radioStop: () => window.did.push('stop') }; });
    await p.goto('file://' + process.argv[2]); await p.waitForTimeout(500);
    const r = {}, text = id => p.textContent('#' + id), seen = id => p.$eval('#' + id, e => !!e.offsetParent), tap = (i, t) => p.evaluate(([i, t]) => Array.from(document.querySelectorAll('.item')[i].querySelectorAll('button')).find(b => b.textContent === t).click(), [i, t]);
    r.closed = await seen('radio'); await tap(1, 'More'); await p.waitForTimeout(400); await tap(1, 'Send by radio'); await p.waitForTimeout(400); r.large = [await p.$eval('#rgo', e => e.disabled), (await text('ri')).slice(0, 9)];
    await tap(0, 'More'); await p.waitForTimeout(400); await tap(0, 'Send by radio'); await p.waitForTimeout(400); r.before = [await text('rt'), (await text('ri')).slice(0, 19)]; await p.screenshot({ path: process.argv[3] + '/ui_radio1.png' });
    await p.selectOption('#rmode', '2'); await p.waitForTimeout(100); r.robust = (await text('ri')).slice(0, 13); await p.selectOption('#rmode', '0'); await p.click('#rgo'); await p.click('#rtone');
    await p.evaluate(() => { window.radio = { op: 'send', name: 'hall.frv', secs: 35, total: 108, sent: 6, frames: 18, route: 'loudspeaker', vol: 40, level: 0 } }); await p.waitForTimeout(500);
    r.sending = [await text('rt'), await text('ri'), await seen('rgo'), await seen('rstop'), await p.$eval('#rrx', e => e.disabled), await p.$eval('#recb', e => e.disabled)]; await p.screenshot({ path: process.argv[3] + '/ui_radio2.png' }); await p.click('#rstop');
    await p.evaluate(() => { window.radio = undefined }); await p.waitForTimeout(500); r.back = [await seen('rgo'), (await text('ri')).slice(0, 5)]; await p.click('#rclose'); await p.waitForTimeout(400); r.shut = await seen('radio');
    await p.click('#rrx'); await p.evaluate(() => { window.radio = { op: 'receive', name: '', secs: 5, total: 0, route: 'microphone', vol: 40, level: 0.4, mode: -1, got: 0, needed: 0, ok: 0, sync: false, snr: 0 } }); await p.waitForTimeout(500); r.listen = await text('rt');
    await p.evaluate(() => { Object.assign(window.radio, { mode: 0, got: 5, needed: 12, ok: 5, sync: true, snr: 9 }) }); await p.waitForTimeout(500); r.getting = [await text('rt'), await text('ri'), await p.$eval('#rbar', e => e.style.width)]; await p.screenshot({ path: process.argv[3] + '/ui_radio3.png' });
    await p.evaluate(() => { window.radio = undefined }); await p.waitForTimeout(500); r.end = await seen('radio'); r.did = await p.evaluate(() => window.did); console.log('radio', JSON.stringify(r));
    const want = { closed: false, large: [true, 'Too large'], before: ['Send hall by radio', '1 min 48 s on air. '], robust: '10 min on air', sending: ['Sending hall: 00:35 of 01:48', 'Frame 6 of 18, loudspeaker. Media volume is 40%: about 75% is best.', false, true, true, true], back: [true, '1 min'], shut: false,
      listen: 'Listening', getting: ['Receiving: 5 of 12', 'Fast, signal 9 dB, 5 good frames', '42%'], end: false, did: [['send', 'hall.frv', 0, 50], 'tone', 'stop', 'receive'] };
    for (const k in want) if (JSON.stringify(r[k]) !== JSON.stringify(want[k])) errors.push('radio: ' + k + ' is ' + JSON.stringify(r[k]) + ', expected ' + JSON.stringify(want[k]));
    await p.close();
  }
  // 0.48.7: the line under the clock says nothing of Hold face still or Faces in Puppet, where they do nothing (the owner read "no face" there)
  {
    const p = await b.newPage({ viewport: { width: 412, height: 470 } });
    await p.goto('file://' + process.argv[2]); await p.waitForTimeout(500);
    const said = [];
    for (const c of ['6', '3']) {
      await p.evaluate(c => { A.status = () => JSON.stringify({ camera: true, avail: '0,1', fhold: true, faceOk: false, holdSeen: false }); const e = document.getElementById('codec'); e.value = c; e.dispatchEvent(new Event('change')); }, c);
      await p.waitForTimeout(1500); said.push(await p.textContent('#enc'));
    }
    console.log('faces line', JSON.stringify(said));
    if (said[0] !== '' || !/face/.test(said[1])) errors.push('faces line: Puppet "' + said[0] + '", Exact "' + said[1] + '"');
    await p.close();
  }
  console.log('errors:', JSON.stringify(errors));
  await b.close();
  process.exitCode = errors.length ? 1 : 0;          // a broken page fails tests/run.sh
})();
