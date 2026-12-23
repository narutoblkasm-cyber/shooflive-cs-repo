/**
 * Quick regression check of the ShoofLive discovery/parsing rules against the
 * captured fixtures, runnable with plain Node (no Android SDK required).
 *
 *   node scripts/verify-parser.mjs
 */
import fs from 'node:fs';
import path from 'node:path';
import assert from 'node:assert/strict';

const dir = path.resolve(import.meta.dirname, '..', 'fixtures');
const read = (n) => fs.readFileSync(path.join(dir, n), 'utf8');

const BASE = 'https://www.shooflive.watch';
const CARD_LINK_RE = /href=["'](https?:\/\/(?:www\.)?shooflive\.(?:watch|cc|xyz|art)\/(series|movies|episode)\/[^"'#?]+)["']/;
const OLD_BASE_RE = /^https?:\/\/(?:www\.)?shooflive\.(?:watch|cc|xyz|art)\//i;
const ARTICLE_RE = /<article[^>]*>([\s\S]*?)<\/article>/g;
const ARTICLE_CLASS_RE = /class="([^"]*)"/;
const TITLE_ATTR_RE = /title="([^"]*)"/;
const TITLE_DIV_RE = /<div class="title">([\s\S]*?)<\/div>/;
const DATA_SRC_RE = /data-src="([^"]+)"/g;
const DATA_SRC_UNQUOTED_RE = /data-src=([^\s>]+)/g;
const SRCSET_RE = /srcset="([^"]+)"/g;
const IMG_SRC_RE = /<img[^>]+src="([^"]+)"/g;
const EPISODE_BOX_RE = /episodeNum[^>]*>([\s\S]*?)<\/div>/;
const SPAN_NUMBER_RE = /<span[^>]*>(\d+)<\/span>/g;
const SEARCH_CARD_RE = /<a([^>]*class="[^"]*slv2-card[^"]*"[^>]*)>([\s\S]*?)<\/a>/g;
const SEARCH_NAME_RE = /<div class="slv2-name">([\s\S]*?)<\/div>/;
const IFRAME_RE = /<iframe[^>]*src="([^"]+)"/g;
const SP_DATA_RE = /<script[^>]*id=["']sp-data["'][^>]*>([\s\S]*?)<\/script>/;
const SP_SERVER_OBJ_RE = /\{[^{}]*"src"\s*:\s*"[^"]+"[^{}]*\}/g;
const SP_NAME_RE = /["']name["']\s*:\s*"([^"]*)"/;
const SP_SRC_RE = /["']src["']\s*:\s*"([^"]*)"/;
const NOSCRIPT_IFRAME_RE = /<noscript>\s*<iframe[^>]*src=["']([^"']+)["']/i;
const PACKER_EVAL_RE = /\}\s*\('(.*)',\s*(.*?),\s*(\d+),\s*'(.*?)'\.split\('\|'\)/s;
const PACKER_WORD_RE = /\b[a-zA-Z0-9_]+\b/g;
const VOE_REDIRECT_RE = /window\.location\.href\s*=\s*'([^']+)';/;
const VOE_PAYLOAD_RE = /\[\s*"([^"]{40,})"\s*]/;

const clean = (s) => s.replace(/<[^>]*>/g, ' ').replace(/\s+/g, ' ').trim();
const normalizeUrl = (s) => (s.startsWith('//') ? 'https:' : '') + s.replace(/\\\//g, '/').replace(/\s/g, '');
const canonicalUrl = (s) => normalizeUrl(s).replace(OLD_BASE_RE, BASE + '/');
const slugToTitle = (u) => {
  const slug = u.replace(/\/+$/, '').split('/').pop();
  try { return decodeURIComponent(slug).replace(/[-_]/g, ' ').trim(); } catch { return slug; }
};

function extractPoster(block) {
  const c = [];
  for (const m of block.matchAll(DATA_SRC_RE)) c.push(m[1]);
  for (const m of block.matchAll(DATA_SRC_UNQUOTED_RE)) c.push(m[1].replace(/^"|"$/g, ''));
  for (const m of block.matchAll(SRCSET_RE)) for (const part of m[1].split(',')) c.push(part.trim().split(' ')[0]);
  for (const m of block.matchAll(IMG_SRC_RE)) c.push(m[1]);
  return c.find((it) => it.startsWith('http') && !it.includes('data:') && !it.includes('placeholder') && !it.includes('wp-content/themes')) ?? null;
}

function parseCards(html) {
  const out = [];
  for (const m of html.matchAll(ARTICLE_RE)) {
    const block = m[1];
    const cls = ARTICLE_CLASS_RE.exec(block)?.[1] ?? '';
    const link = CARD_LINK_RE.exec(block);
    if (!link) continue;
    const url = canonicalUrl(link[1]);
    const titleAttr = TITLE_ATTR_RE.exec(block)?.[1];
    const titleDiv = TITLE_DIV_RE.exec(block)?.[1];
    const title = (titleAttr && clean(titleAttr)) || (titleDiv && clean(titleDiv)) || slugToTitle(url);
    const box = EPISODE_BOX_RE.exec(block)?.[1];
    const eps = box ? [...box.matchAll(SPAN_NUMBER_RE)].map((x) => Number(x[1])) : [];
    out.push({ type: link[2], url, title, poster: extractPoster(block), episode: eps.length ? eps[eps.length - 1] : null, isSlide: cls.includes('slx-') });
  }
  return out;
}

function parseSearchCards(html) {
  const out = [];
  for (const m of html.matchAll(SEARCH_CARD_RE)) {
    const link = CARD_LINK_RE.exec(m[1]);
    if (!link) continue;
    const url = canonicalUrl(link[1]);
    const name = SEARCH_NAME_RE.exec(m[2])?.[1] || TITLE_ATTR_RE.exec(m[1])?.[1] || slugToTitle(url);
    out.push({ type: link[2], url, title: clean(name), poster: extractPoster(m[2]) });
  }
  return out;
}

function parsePlayerServers(html) {
  const data = SP_DATA_RE.exec(html)?.[1];
  if (!data) return [];
  const out = [];
  for (const obj of data.matchAll(SP_SERVER_OBJ_RE)) {
    const src = normalizeUrl(SP_SRC_RE.exec(obj[0])?.[1] ?? '');
    if (!src.startsWith('http')) continue;
    out.push({ name: clean(SP_NAME_RE.exec(obj[0])?.[1] ?? '') || 'سيرفر', href: src });
  }
  return out;
}

function unPacker(html) {
  const m = PACKER_EVAL_RE.exec(html);
  if (!m) return null;
  const payload = m[1].replace(/\\'/g, "'");
  const radix = Number(m[2]);
  const symtab = m[4].split('|');
  let s = payload, offset = 0;
  for (const w of payload.matchAll(PACKER_WORD_RE)) {
    const x = parseInt(w[0], radix);
    if (!Number.isFinite(x) || !symtab[x]) continue;
    const start = w.index + offset, end = w.index + w[0].length + offset;
    s = s.slice(0, start) + symtab[x] + s.slice(end);
    offset += symtab[x].length - w[0].length;
  }
  return s;
}

// ---- checks
assert.equal(canonicalUrl('https://shooflive.watch/series/test/'), BASE + '/series/test/');
assert.equal(slugToTitle('https://www.shooflive.watch/series/%d9%85%d8%b3%d9%84%d8%b3%d9%84-%d8%a3%d8%b4%d8%b1%d9%81-%d8%aa%d9%8a%d9%83/'), 'مسلسل أشرف تيك');

const home = parseCards(read('site_home.html'));
assert.ok(home.length >= 50, `home cards: ${home.length}`);
assert.ok(home.some((c) => c.isSlide && c.type === 'series'));
assert.ok(home.some((c) => !c.isSlide && c.type === 'episode' && c.episode));
assert.ok(home.every((c) => c.url.startsWith(BASE + '/')));
assert.ok(home.every((c) => c.poster));

const series = parseCards(read('site_series.html'));
assert.ok(series.some((c) => c.type === 'episode' && c.episode));

const episode = read('site_episode.html');
assert.ok(episode.includes('<h1>مسلسل حبك نار الحلقة 16 مترجمة</h1>'));
assert.match(episode, /<iframe[^>]*src="https:\/\/shooof\.online\/play\/sevdan-bir-ates\.S01E16"/);
assert.match(episode, /"embedUrl":"https:\/\/www\.shooflive\.watch\/embed\/16990\/"/);

const embedIframe = /<iframe[^>]*src="([^"]+)"/.exec(read('site_embed.html'))[1];
assert.equal(embedIframe, 'https://shooof.online/play/sevdan-bir-ates.S01E16/');

for (const n of ['site_play.html', 'site_play2.html']) {
  const servers = parsePlayerServers(read(n));
  assert.equal(servers.length, 4, `${n} server count`);
  assert.ok(servers.some((s) => s.href.includes('cdnplus.sbs/embed-')));
  assert.ok(servers.some((s) => s.href.includes('voe.sx/e/')));
}
assert.equal(NOSCRIPT_IFRAME_RE.exec(read('site_play.html'))[1], 'https://cdnplus.sbs/embed-rksiz0h4bkch.html');

const search = parseSearchCards(read('site_search.html'));
assert.equal(search.length, 1);
assert.equal(search[0].title, 'مسلسل حبك نار');
assert.ok(search[0].url.startsWith(BASE + '/series/'));

const rest = JSON.parse(read('site_rest.json'));
assert.ok(rest.length > 0);
assert.ok(rest.every((it) => canonicalUrl(it.url).startsWith(BASE + '/episode/')));

const cdn = unPacker(read('site_cdnplus.html'));
assert.ok(cdn && cdn.includes('master.m3u8'));
const redirect = VOE_REDIRECT_RE.exec(read('site_voe.html'))?.[1];
assert.ok(redirect && redirect.includes('brittanytotalunder.com/e/'));
assert.ok(VOE_PAYLOAD_RE.test(read('site_voe_real.html')));

console.log('OK — all ShoofLive parser checks passed');
