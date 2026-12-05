import fs from "node:fs";
import path from "node:path";

const ROOT = "/data/user/0/com.celoext/files/tmp/opencode/cf-new";
const TEXT = "Copyright (c) 2026 Cryndal Software\n\nThis Source Code Form is subject to the terms of the Mozilla Public\nLicense, v. 2.0. If a copy of the MPL was not distributed with this\nfile, You can obtain one at https://mozilla.org/MPL/2.0/.\n";

const BLOCK = "/*\n * " + TEXT.trim().split("\n").join("\n * ") + "\n */\n";
const HASH = "# " + TEXT.trim().split("\n").join("\n# ") + "\n";
const XML = "<!--\n  " + TEXT.trim().split("\n").join("\n  ") + "\n-->\n";

function walk(dir, out = []) {
  for (const name of fs.readdirSync(dir)) {
    if (name === ".git" || name === "build" || name === ".gradle") continue;
    const p = path.join(dir, name);
    const st = fs.statSync(p);
    if (st.isDirectory()) walk(p, out);
    else out.push(p);
  }
  return out;
}

const files = walk(ROOT).filter(f => {
  const r = path.relative(ROOT, f);
  if (r.startsWith("screenshots/") || r === "LICENSE" || r === "README.md" || r === "metadata.json") return false;
  return /\.(kt|xml|kts|ya?ml|pro|toml|properties|gitignore)$/.test(r) || r === "gradlew" || r === ".gitignore";
});

let n = 0, skip = 0;
for (const f of files) {
  let s = fs.readFileSync(f, "utf8");
  if (s.includes("Mozilla Public")) { skip++; continue; }
  const r = path.relative(ROOT, f);
  let header;
  if (r.endsWith(".kt")) header = BLOCK;
  else if (r.endsWith(".xml")) {
    const m = s.match(/^<\?xml[^>]*\?>\s*\n/);
    header = m ? m[0] + XML : XML;
    if (m) { fs.writeFileSync(f, header + s.slice(m[0].length)); n++; continue; }
  }
  else if (r.endsWith(".kts")) header = HASH;
  else if (r === "gradlew") {
    const nl = s.indexOf("\n");
    header = s.slice(0, nl + 1) + HASH;
    fs.writeFileSync(f, header + s.slice(nl + 1)); n++; continue;
  }
  else header = HASH;
  fs.writeFileSync(f, header + s);
  n++;
}
console.log("headers added:", n, "already had:", skip, "total:", files.length);
