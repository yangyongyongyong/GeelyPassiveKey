const ORIGIN = 'https://geelyupdate.mq.lucadesign.uk';
const GITHUB_REPO = 'yangyongyongyong/GeelyPassiveKey';
const GITHUB_LATEST_MANIFEST = `https://github.com/${GITHUB_REPO}/releases/latest/download/update.json`;
const GITHUB_RELEASE_PREFIX = `https://github.com/${GITHUB_REPO}/releases/download/`;
const APK_CONTENT_TYPE = 'application/vnd.android.package-archive';
const APK_PATTERN = /^GeelyPassiveKey-v[A-Za-z0-9._-]{1,80}-\d+\.apk$/;
const FALLBACK_ETAG = 'W/"geelyupdate-unavailable"';
const BETA_MANIFEST_KEY = 'beta:manifest';
const BETA_UID_KEY = 'beta:uids';
const BETA_APK_PREFIX = 'beta:apk:';
const BETA_MAX_APK_BYTES = 5 * 1024 * 1024;
const BETA_UID_PATTERN = /^GPK-[0-9A-F]{4}(?:-[0-9A-F]{4}){4}$/;

export function isBetaUid(value) {
  return typeof value === 'string' && BETA_UID_PATTERN.test(value.trim().toUpperCase());
}

export function normalizeUidList(value) {
  const items = Array.isArray(value) ? value : String(value || '').split(/[\s,]+/);
  return [...new Set(items
    .map((item) => String(item || '').trim().toUpperCase())
    .filter((item) => BETA_UID_PATTERN.test(item)))];
}

export function betaManifest(payload, origin = ORIGIN) {
  const versionName = String(payload?.versionName || '');
  const versionCode = Number(payload?.versionCode || 0);
  const apkName = String(payload?.apkName || '');
  const sha256 = String(payload?.sha256 || '').toLowerCase();
  const size = Number(payload?.size || 0);
  if (!/^[A-Za-z0-9._-]{1,40}$/.test(versionName)) throw new Error('invalid versionName');
  if (!Number.isSafeInteger(versionCode) || versionCode <= 0) throw new Error('invalid versionCode');
  if (!APK_PATTERN.test(apkName)) throw new Error('invalid apkName');
  if (!apkName.includes(`-${versionCode}.apk`)) throw new Error('apkName versionCode mismatch');
  if (!/^sha256:[0-9a-f]{64}$/.test(sha256)) throw new Error('invalid sha256');
  if (!Number.isSafeInteger(size) || size <= 0 || size > BETA_MAX_APK_BYTES) {
    throw new Error('invalid size');
  }
  return {
    versionName,
    versionCode,
    apkName,
    apkUrl: `${origin}/beta/releases/${versionName}/${apkName}`,
    sha256,
    size
  };
}


export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (url.pathname === '/admin/beta') {
      if (request.method === 'GET') return adminGetBeta(request, env);
      if (request.method === 'POST') return adminUploadBeta(request, env);
      return json({ ok: false, code: 'METHOD_NOT_ALLOWED', message: 'GET or POST required' }, 405);
    }
    if (request.method !== 'GET' && request.method !== 'HEAD') {
      return json({ ok: false, code: 'METHOD_NOT_ALLOWED', message: 'GET or HEAD required' }, 405);
    }
    if (url.pathname === '/') {
      return json({
        ok: true,
        service: 'geelypassivekey-update',
        mode: 'github-release-edge-cache+private-beta-kv',
        manifest: '/update.json',
        beta: '/beta/update.json',
        releases: '/releases/<versionName>/<apkName>',
        betaReleases: '/beta/releases/<versionName>/<apkName>',
        health: '/v1/health'
      });
    }
    if (url.pathname === '/v1/health') {
      return json({
        ok: true,
        service: 'geelypassivekey-update',
        mode: 'github-release-edge-cache+private-beta-kv',
        r2: false,
        betaStore: 'kv',
        betaAuth: 'uid+token'
      });
    }
    if (url.pathname === '/update.json') return serveManifest(request, ctx);
    if (url.pathname === '/beta/update.json') return serveBetaManifest(request, env);
    const betaRoute = parseBetaReleasePath(url.pathname);
    if (betaRoute) return serveBetaRelease(request, env, betaRoute);
    const route = parseReleasePath(url.pathname);
    if (route) return serveRelease(request, ctx, route);
    return json({ ok: false, code: 'NOT_FOUND', message: 'Object not found' }, 404);
  }
};

export function parseBetaReleasePath(pathname) {
  const apk = /^\/beta\/releases\/([A-Za-z0-9._-]{1,40})\/(GeelyPassiveKey-v[A-Za-z0-9._-]{1,80}-\d+\.apk)$/.exec(pathname || '');
  return apk ? { kind: 'apk', versionName: apk[1], name: apk[2] } : null;
}

function requestUid(request) {
  const header = request.headers.get('x-geely-uid') || '';
  const query = new URL(request.url).searchParams.get('uid') || '';
  return String(header || query).trim().toUpperCase();
}

async function isBetaAllowed(request, env) {
  // 访问令牌是主门禁：公开 APK 里没有令牌，即使 UID 泄露也拿不到 beta。
  const expectedToken = String(env?.BETA_CLIENT_TOKEN || '');
  if (!expectedToken) return false;
  const token = String(request.headers.get('x-geely-beta-token') || '').trim();
  if (!constantTimeEquals(token, expectedToken)) return false;
  const uid = requestUid(request);
  if (!isBetaUid(uid)) return false;
  const envList = normalizeUidList(env?.BETA_UIDS);
  if (envList.includes(uid)) return true;
  if (!env?.BETA) return false;
  const stored = await env.BETA.get(BETA_UID_KEY);
  return normalizeUidList(stored).includes(uid);
}

function constantTimeEquals(left, right) {
  if (typeof left !== 'string' || typeof right !== 'string') return false;
  if (left.length !== right.length) return false;
  let difference = 0;
  for (let index = 0; index < left.length; index++) {
    difference |= left.charCodeAt(index) ^ right.charCodeAt(index);
  }
  return difference === 0;
}

function isAdmin(request, env) {
  const header = request.headers.get('authorization') || '';
  const token = header.startsWith('Bearer ') ? header.slice(7).trim() : '';
  return Boolean(token) && Boolean(env?.ADMIN_TOKEN) && token === env.ADMIN_TOKEN;
}

function notFound() {
  return json({ ok: false, code: 'NOT_FOUND', message: 'Object not found' }, 404);
}

async function serveBetaManifest(request, env) {
  if (!(await isBetaAllowed(request, env))) return notFound();
  if (!env?.BETA) return json({ ok: false, code: 'BETA_STORE_MISSING' }, 503);
  const raw = await env.BETA.get(BETA_MANIFEST_KEY);
  if (!raw) return json({ ok: false, code: 'BETA_NOT_PUBLISHED' }, 404);
  const body = JSON.stringify(JSON.parse(raw), null, 2);
  const etag = await etagFor(body);
  const response = new Response(body, {
    status: 200,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'private, no-store',
      etag,
      'x-content-type-options': 'nosniff',
      'x-robots-tag': 'noindex'
    }
  });
  return conditionalResponse(request, response);
}

async function serveBetaRelease(request, env, route) {
  if (!(await isBetaAllowed(request, env))) return notFound();
  if (!env?.BETA) return json({ ok: false, code: 'BETA_STORE_MISSING' }, 503);
  const rawManifest = await env.BETA.get(BETA_MANIFEST_KEY);
  if (!rawManifest) return notFound();
  let manifest;
  try {
    manifest = JSON.parse(rawManifest);
  } catch (error) {
    return json({ ok: false, code: 'BETA_MANIFEST_INVALID' }, 500);
  }
  if (manifest.apkName !== route.name || manifest.versionName !== route.versionName) return notFound();
  const bytes = await env.BETA.get(BETA_APK_PREFIX + route.name, 'arrayBuffer');
  if (!bytes) return notFound();
  const headers = new Headers({
    'content-type': APK_CONTENT_TYPE,
    'content-length': String(bytes.byteLength),
    'cache-control': 'private, no-store',
    'content-disposition': `attachment; filename="${route.name}"`,
    'x-content-type-options': 'nosniff',
    'x-robots-tag': 'noindex'
  });
  return new Response(request.method === 'HEAD' ? null : bytes, { status: 200, headers });
}

async function adminGetBeta(request, env) {
  if (!isAdmin(request, env)) return json({ ok: false, code: 'UNAUTHORIZED' }, 401);
  if (!env?.BETA) return json({ ok: false, code: 'BETA_STORE_MISSING' }, 503);
  const raw = await env.BETA.get(BETA_MANIFEST_KEY);
  const uids = normalizeUidList(await env.BETA.get(BETA_UID_KEY));
  return json({
    ok: true,
    manifest: raw ? JSON.parse(raw) : null,
    uidCount: uids.length
  });
}

async function adminUploadBeta(request, env) {
  if (!isAdmin(request, env)) return json({ ok: false, code: 'UNAUTHORIZED' }, 401);
  if (!env?.BETA) return json({ ok: false, code: 'BETA_STORE_MISSING' }, 503);
  let payload;
  try {
    payload = await request.json();
  } catch (error) {
    return json({ ok: false, code: 'INVALID_JSON' }, 400);
  }
  let manifest;
  try {
    manifest = betaManifest(payload, new URL(request.url).origin);
  } catch (error) {
    return json({ ok: false, code: 'INVALID_MANIFEST', message: toString(error) }, 400);
  }
  let bytes;
  try {
    const binary = atob(String(payload.apkBase64 || ''));
    bytes = Uint8Array.from(binary, (char) => char.charCodeAt(0));
  } catch (error) {
    return json({ ok: false, code: 'INVALID_APK_BASE64' }, 400);
  }
  if (bytes.byteLength !== manifest.size) {
    return json({ ok: false, code: 'APK_SIZE_MISMATCH', message: `expected ${manifest.size}, got ${bytes.byteLength}` }, 400);
  }
  if (manifest.size > BETA_MAX_APK_BYTES) {
    return json({ ok: false, code: 'APK_TOO_LARGE' }, 413);
  }
  const digest = await sha256Hex(bytes);
  const expected = manifest.sha256.slice('sha256:'.length);
  if (digest !== expected) {
    return json({ ok: false, code: 'APK_SHA256_MISMATCH' }, 400);
  }
  const previousRaw = await env.BETA.get(BETA_MANIFEST_KEY);
  if (previousRaw) {
    try {
      const previous = JSON.parse(previousRaw);
      if (!payload.force && Number(previous.versionCode || 0) >= manifest.versionCode) {
        return json({
          ok: false,
          code: 'VERSION_NOT_NEWER',
          message: `current beta versionCode ${previous.versionCode} >= ${manifest.versionCode}`
        }, 409);
      }
    } catch (error) {
      // 旧清单损坏不阻塞新发布。
    }
  }
  const uids = normalizeUidList(payload.uids);
  if (uids.length > 0) {
    await env.BETA.put(BETA_UID_KEY, uids.join('\n'));
  }
  await env.BETA.put(BETA_APK_PREFIX + manifest.apkName, bytes);
  await env.BETA.put(BETA_MANIFEST_KEY, JSON.stringify(manifest));
  if (previousRaw) {
    try {
      const previous = JSON.parse(previousRaw);
      if (previous.apkName && previous.apkName !== manifest.apkName) {
        await env.BETA.delete(BETA_APK_PREFIX + previous.apkName);
      }
    } catch (error) {
      // ignore
    }
  }
  return json({ ok: true, manifest, uidCount: uids.length });
}

async function sha256Hex(bytes) {
  const digest = await crypto.subtle.digest('SHA-256', bytes);
  return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, '0')).join('');
}

export function parseReleasePath(pathname) {
  const apk = /^\/releases\/([A-Za-z0-9._-]{1,40})\/(GeelyPassiveKey-v[A-Za-z0-9._-]{1,80}-\d+\.apk)$/.exec(pathname || '');
  if (apk) return { kind: 'apk', versionName: apk[1], name: apk[2] };
  const sha = /^\/releases\/([A-Za-z0-9._-]{1,40})\/(GeelyPassiveKey-v[A-Za-z0-9._-]{1,80}-\d+\.apk\.sha256)$/.exec(pathname || '');
  if (sha) return { kind: 'sha256', versionName: sha[1], name: sha[2] };
  return null;
}

export function rewriteManifest(raw, origin = ORIGIN) {
  if (!raw || typeof raw !== 'object') throw new Error('manifest is not an object');
  const versionName = String(raw.versionName || '');
  const versionCode = Number(raw.versionCode || 0);
  const apkName = String(raw.apkName || '');
  const upstreamUrl = String(raw.apkUrl || '');
  const sha256 = String(raw.sha256 || '');
  const size = Number(raw.size || 0);
  if (!/^[A-Za-z0-9._-]{1,40}$/.test(versionName)) throw new Error('invalid versionName');
  if (!Number.isSafeInteger(versionCode) || versionCode <= 0) throw new Error('invalid versionCode');
  if (!APK_PATTERN.test(apkName)) throw new Error('invalid apkName');
  if (!apkName.includes(`-${versionCode}.apk`)) throw new Error('apkName versionCode mismatch');
  if (!upstreamUrl.startsWith(GITHUB_RELEASE_PREFIX + `v${versionName}/`)) {
    throw new Error('upstream apkUrl is not this GitHub project');
  }
  if (!sha256.toLowerCase().startsWith('sha256:') || !/^sha256:[0-9a-f]{64}$/i.test(sha256)) {
    throw new Error('invalid sha256');
  }
  if (!Number.isSafeInteger(size) || size <= 0) throw new Error('invalid size');
  return {
    versionName,
    versionCode,
    apkName,
    apkUrl: `${origin}/releases/${versionName}/${apkName}`,
    sha256: sha256.toLowerCase(),
    size
  };
}

async function serveManifest(request, ctx) {
  const cache = caches.default;
  const cacheKey = new Request(`${ORIGIN}/update.json`, { method: 'GET' });
  const forceRefresh = new URL(request.url).searchParams.has('refresh');
  let response = forceRefresh ? undefined : await cacheMatch(cache, cacheKey);
  if (!response) {
    let upstream;
    try {
      upstream = await fetch(GITHUB_LATEST_MANIFEST, {
        headers: { 'user-agent': 'GeelyPassiveKey-update-worker/1.0', accept: 'application/json' },
        cf: { cacheTtl: 60, cacheEverything: true }
      });
    } catch (error) {
      console.error('manifest_fetch_failed', toString(error));
      return json({ ok: false, code: 'UPSTREAM_UNAVAILABLE', message: 'GitHub manifest unavailable' }, 503);
    }
    if (!upstream.ok) {
      return json({ ok: false, code: 'UPSTREAM_ERROR', message: `GitHub manifest returned ${upstream.status}` }, 502);
    }
    let manifest;
    try {
      manifest = rewriteManifest(await upstream.json(), new URL(request.url).origin);
    } catch (error) {
      console.error('manifest_invalid', toString(error));
      return json({ ok: false, code: 'INVALID_MANIFEST', message: 'Upstream update.json is invalid' }, 502);
    }
    const body = JSON.stringify(manifest, null, 2);
    const etag = await etagFor(body);
    response = new Response(body, {
      status: 200,
      headers: {
        'content-type': 'application/json; charset=utf-8',
        'cache-control': 'public, max-age=300, must-revalidate',
        etag,
        'x-content-type-options': 'nosniff',
        'x-robots-tag': 'noindex',
        'access-control-allow-origin': '*'
      }
    });
    cachePut(ctx, cache, cacheKey, response);
  }
  return conditionalResponse(request, response);
}

async function serveRelease(request, ctx, route) {
  if (route.kind === 'apk' && !APK_PATTERN.test(route.name)) {
    return json({ ok: false, code: 'INVALID_APK', message: 'Invalid APK name' }, 400);
  }
  const cache = caches.default;
  const url = new URL(request.url);
  const cacheKey = new Request(`${url.origin}${url.pathname}`, { method: 'GET' });
  let response = await cacheMatch(cache, cacheKey);
  if (!response) {
    const upstreamUrl = `${GITHUB_RELEASE_PREFIX}v${route.versionName}/${route.name}`;
    let upstream;
    try {
      upstream = await fetch(upstreamUrl, {
        method: request.method,
        headers: { 'user-agent': 'GeelyPassiveKey-update-worker/1.0' },
        redirect: 'follow'
      });
    } catch (error) {
      console.error('release_fetch_failed', { url: upstreamUrl, error: toString(error) });
      return json({ ok: false, code: 'UPSTREAM_UNAVAILABLE', message: 'GitHub release unavailable' }, 503);
    }
    if (!upstream.ok) {
      return json({ ok: false, code: 'UPSTREAM_ERROR', message: `GitHub release returned ${upstream.status}` }, route.kind === 'apk' ? 502 : 404);
    }
    const contentType = route.kind === 'apk' ? APK_CONTENT_TYPE : 'text/plain; charset=utf-8';
    const cacheSeconds = route.kind === 'apk' ? 31_536_000 : 86_400;
    const headers = new Headers({
      'content-type': contentType,
      'cache-control': `public, max-age=${cacheSeconds}, immutable`,
      etag: await etagFor(`${route.versionName}|${route.name}|${upstream.headers.get('etag') || ''}`),
      'x-content-type-options': 'nosniff',
      'x-robots-tag': 'noindex',
      'access-control-allow-origin': '*'
    });
    const length = upstream.headers.get('content-length');
    if (length) headers.set('content-length', length);
    if (route.kind === 'apk') headers.set('content-disposition', `attachment; filename="${route.name}"`);
    response = new Response(request.method === 'HEAD' ? null : upstream.body, { status: 200, headers });
    if (request.method === 'GET') cachePut(ctx, cache, cacheKey, response);
  }
  return conditionalResponse(request, response);
}

async function cacheMatch(cache, key) {
  try {
    return await cache.match(key);
  } catch (error) {
    console.error('cache_match_failed', toString(error));
    return undefined;
  }
}

function cachePut(ctx, cache, key, response) {
  try {
    ctx.waitUntil(cache.put(key, response.clone()).catch((error) => {
      console.error('cache_put_failed', toString(error));
    }));
  } catch (error) {
    console.error('cache_schedule_failed', toString(error));
  }
}

function conditionalResponse(request, response) {
  const etag = response.headers.get('etag') || FALLBACK_ETAG;
  if (request.headers.get('if-none-match') === etag) {
    return new Response(null, {
      status: 304,
      headers: {
        etag,
        'cache-control': response.headers.get('cache-control') || 'public, max-age=300'
      }
    });
  }
  if (request.method === 'HEAD') {
    return new Response(null, { status: response.status, headers: response.headers });
  }
  return response;
}

async function etagFor(value) {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(value));
  const hex = [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, '0')).join('');
  return `"gpk-${hex.slice(0, 24)}"`;
}

function toString(error) {
  return error instanceof Error ? error.message : String(error);
}

function json(value, status = 200) {
  return new Response(JSON.stringify(value), {
    status,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'no-store',
      'x-content-type-options': 'nosniff',
      'x-robots-tag': 'noindex'
    }
  });
}
