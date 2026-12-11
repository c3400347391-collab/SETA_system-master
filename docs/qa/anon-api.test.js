// 未登录访问所有 JSON 接口，要求返回业务错误（JSON / 文本），不得出现 500。
// usage: node anon-api.test.js [baseUrl]
const http = require('http');
const BASE = process.argv[2] || 'http://127.0.0.1:8080';
const U = new URL(BASE);

function req(method, path, body, ctype) {
  return new Promise((resolve, reject) => {
    const headers = {};
    if (body != null) { headers['Content-Type'] = ctype; headers['Content-Length'] = Buffer.byteLength(body); }
    const r = http.request({ host: U.hostname, port: U.port || 80, path, method, headers }, (res) => {
      let d = ''; res.on('data', (c) => (d += c));
      res.on('end', () => resolve({ status: res.statusCode, text: d }));
    });
    r.on('error', reject);
    if (body != null) r.write(body);
    r.end();
  });
}

const { execSync } = require('child_process');
// 从控制器源码里抓出所有 @PostMapping/@GetMapping 的 JSON 接口
const fs = require('fs');
const path = require('path');
const ROOT = process.argv[3] || '.';
function walk(d, out = []) {
  for (const n of fs.readdirSync(d)) {
    const p = path.join(d, n);
    const st = fs.statSync(p);
    if (st.isDirectory()) walk(p, out);
    else if (n.endsWith('Controller.java')) out.push(p);
  }
  return out;
}

const endpoints = [];
for (const f of walk(path.join(ROOT, 'src/main/java'))) {
  const src = fs.readFileSync(f, 'utf8');
  const re = /@(Post|Get)Mapping\(\s*(?:value\s*=\s*)?["'](\/[^"']+)["']/g;
  let m;
  while ((m = re.exec(src))) {
    endpoints.push({ method: m[1].toUpperCase(), path: m[2] });
  }
}

(async () => {
  const fails = [];
  let checked = 0;
  for (const e of endpoints) {
    // 跳过纯导出/下载类接口（未登录返回空文件属正常）
    if (/download|export|template|preview/i.test(e.path)) continue;
    checked++;
    const body = e.method === 'POST' ? '{}' : null;
    let r;
    try { r = await req(e.method, e.path, body, 'application/text'); } catch (err) { fails.push({ ...e, status: -1, text: err.message }); continue; }
    if (r.status >= 500) fails.push({ ...e, status: r.status, text: r.text.slice(0, 80) });
  }
  console.log(`anonymous requests: ${checked}, 5xx: ${fails.length}`);
  for (const f of fails) console.log(`[5xx] ${f.method} ${f.path} -> ${f.status} ${f.text.replace(/\s+/g, ' ')}`);
  process.exit(fails.length ? 1 : 0);
})();