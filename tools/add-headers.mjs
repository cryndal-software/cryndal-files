// Copyright (c) 2026 Cryndal Software
//
// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

// Add the Cryndal copyright and MPL-2.0 header to source files that lack it.
// Run by GitHub Actions on every push; safe to run twice.
import fs from "node:fs";
import path from "node:path";

const ROOT = path.resolve(import.meta.dirname, "..");

const TEXT = [
  "Copyright (c) 2026 Cryndal Software",
  "",
  "This Source Code Form is subject to the terms of the Mozilla Public",
  "License, v. 2.0. If a copy of the MPL was not distributed with this",
  "file, You can obtain one at https://mozilla.org/MPL/2.0/.",
].join("\n");

const line = (indent, prefix, text) => (indent + prefix + text).replace(/[ \t]+$/, "");
const block = (indent) => "/*\n" + TEXT.split("\n").map(l => line(indent, " * ", l)).join("\n") + "\n" + indent + "*/\n";
const hash = (indent) => TEXT.split("\n").map(l => line(indent, "# ", l)).join("\n") + "\n";
const slash = (indent) => TEXT.split("\n").map(l => line(indent, "// ", l)).join("\n") + "\n";
const xml = (indent) => "<!--\n" + TEXT.split("\n").map(l => indent + "  " + l).join("\n") + "\n" + indent + "-->\n";

const SKIP = new Set(["LICENSE", "README.md", "metadata.json", "gradlew.bat"]);
const EXTS = new Set([".kt", ".xml", ".kts", ".yml", ".yaml", ".pro", ".toml", ".properties"]);

function walk(dir, out = []) {
  for (const name of fs.readdirSync(dir)) {
    if (name === ".git" || name === "build" || name === ".gradle" || name === "screenshots") continue;
    const p = path.join(dir, name);
    const st = fs.statSync(p);
    if (st.isDirectory()) walk(p, out);
    else out.push(p);
  }
  return out;
}

let changed = 0;
for (const file of walk(ROOT)) {
  const rel = path.relative(ROOT, file);
  const base = path.basename(file);
  const ext = path.extname(file);
  if (SKIP.has(base)) continue;
  const special = base === ".gitignore" || base === "gradlew";
  if (!special && !EXTS.has(ext)) continue;

  let src = fs.readFileSync(file, "utf8");
  if (src.includes("Mozilla Public")) continue;

  let header;
  if (ext === ".kt") header = block("");
  else if (ext === ".xml") {
    const decl = src.match(/^<\?xml[^>]*\?>\s*\n/);
    header = decl ? decl[0] + xml("") : xml("");
    src = decl ? src.slice(decl[0].length) : src;
  } else if (base === "gradlew") {
    const nl = src.indexOf("\n");
    header = src.slice(0, nl + 1) + hash("");
    src = src.slice(nl + 1);
  } else if (ext === ".kts") header = slash("");
  else header = hash("");

  fs.writeFileSync(file, header + src);
  console.log("header:", rel);
  changed++;
}
console.log(`files changed: ${changed}`);