// 逐帧渲染宣传片：用无头 Chromium 打开 index.html，按时间轴 seek(t) 截图，送进 ffmpeg 编码，再混入 BGM 与音效。
//
// 依赖：playwright-core（任意目录安装后用 NODE_PATH 指过来）、ffmpeg、Playwright 缓存的 Chromium。
//   NODE_PATH=<装了 playwright-core 的 node_modules> node presentation/promo/render.cjs
//   NODE_PATH=... node presentation/promo/render.cjs --stills 3,17.2,34   # 只导出若干时刻的静帧检查
const { chromium } = require('playwright-core');
const { spawn, execFileSync } = require('child_process');
const fs = require('fs');
const os = require('os');
const path = require('path');

const ROOT = path.resolve(__dirname, '../..');
const HTML = 'file://' + path.join(__dirname, 'index.html') + '?render=1';
const OUT_DIR = __dirname;
const FPS = 30;
const W = 1920, H = 1080;
const SFX = path.join(ROOT, 'android-assets/audio/sfx');
const BGM = path.join(ROOT, 'android-assets/audio/bgm/bgm_day.ogg');

// 音效时间点与时间轴 index.html 对齐（合成命中 = 开始 + 0.55s）
const CUES = [
  [16.5 + 0.55, 'sfx_merge_low', 0.7],
  [18.0 + 0.55, 'sfx_merge_mid', 0.7],
  [19.5 + 0.55, 'sfx_merge_high', 0.7],
  [21.3, 'sfx_order_complete', 0.6],
  [22.0, 'sfx_coin_fly', 0.5],
  [33.0, 'sfx_build_step', 0.45],
  [34.55, 'sfx_build_step', 0.45],
  [36.1, 'sfx_build_step', 0.45],
  [40.35, 'sfx_cat_orange', 0.5],
  [42.45, 'sfx_cat_calico', 0.45],
  [51.4, 'sfx_build_reveal', 0.65],
];

function findChromium() {
  const cache = path.join(os.homedir(), 'Library/Caches/ms-playwright');
  const dirs = fs.readdirSync(cache).filter(d => /^chromium-\d+$/.test(d)).sort((a, b) => b.split('-')[1] - a.split('-')[1]);
  for (const d of dirs) {
    const p = path.join(cache, d, 'chrome-mac-arm64/Google Chrome for Testing.app/Contents/MacOS/Google Chrome for Testing');
    if (fs.existsSync(p)) return p;
  }
  return undefined; // 交给 playwright-core 自己找
}

(async () => {
  const args = process.argv.slice(2);
  const stillsIdx = args.indexOf('--stills');
  const browser = await chromium.launch({ executablePath: findChromium(), args: ['--allow-file-access-from-files', '--font-render-hinting=none'] });
  const page = await browser.newPage({ viewport: { width: W, height: H }, deviceScaleFactor: 1 });
  page.on('pageerror', e => console.error('page error:', e.message));
  await page.goto(HTML);
  await page.evaluate(() => window.whenReady);
  const duration = await page.evaluate(() => window.DURATION);

  if (stillsIdx >= 0) {
    const times = args[stillsIdx + 1].split(',').map(Number);
    const dir = args[stillsIdx + 2] || path.join(OUT_DIR, 'stills');
    fs.mkdirSync(dir, { recursive: true });
    for (const t of times) {
      await page.evaluate(t => window.seek(t), t);
      await page.screenshot({ path: path.join(dir, `t${t.toFixed(2)}.png`) });
    }
    await browser.close();
    console.log('stills ->', dir);
    return;
  }

  const silent = path.join(os.tmpdir(), 'cathouse_promo_silent.mp4');
  const ff = spawn('ffmpeg', ['-loglevel', 'error', '-y', '-f', 'image2pipe', '-framerate', String(FPS), '-c:v', 'png', '-i', '-',
    '-c:v', 'libx264', '-preset', 'slow', '-crf', '16', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', silent], { stdio: ['pipe', 'inherit', 'inherit'] });
  const frames = Math.round(duration * FPS);
  for (let i = 0; i < frames; i++) {
    await page.evaluate(t => window.seek(t), i / FPS);
    const buf = await page.screenshot({ type: 'png' });
    if (!ff.stdin.write(buf)) await new Promise(r => ff.stdin.once('drain', r));
    if (i % 150 === 0) console.log(`frame ${i}/${frames}`);
  }
  ff.stdin.end();
  await new Promise(r => ff.on('close', r));
  await browser.close();

  // 混音：BGM 淡入淡出 + 音效
  const inputs = ['-i', silent, '-i', BGM];
  const filters = [`[1:a]atrim=0:${duration},asetpts=PTS-STARTPTS,afade=t=in:st=0:d=1.2,afade=t=out:st=${duration - 3}:d=3,volume=0.85[bgm]`];
  const mixes = ['[bgm]'];
  CUES.forEach(([t, name, vol], k) => {
    inputs.push('-i', path.join(SFX, name + '.ogg'));
    const ms = Math.round(t * 1000);
    filters.push(`[${k + 2}:a]adelay=${ms}|${ms},volume=${vol}[s${k}]`);
    mixes.push(`[s${k}]`);
  });
  filters.push(`${mixes.join('')}amix=inputs=${mixes.length}:normalize=0:duration=first,alimiter=limit=0.95[a]`);
  const out = path.join(OUT_DIR, 'CatHouseMerge_promo.mp4');
  execFileSync('ffmpeg', ['-loglevel', 'error', '-y', ...inputs, '-filter_complex', filters.join(';'),
    '-map', '0:v', '-map', '[a]', '-c:v', 'copy', '-c:a', 'aac', '-b:a', '192k', '-shortest', '-movflags', '+faststart', out], { stdio: 'inherit' });
  fs.unlinkSync(silent);
  console.log('done ->', out);
})();
