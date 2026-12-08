#!/usr/bin/env node
/**
 * Generates unified Chinese-first Release Notes for OPL Link Android
 * via gaofeng21cn/opl-release's shared generate-product-notes.mjs
 * (deepseek-flash -> gpt-6-luna -> copilot-auto -> mechanical fallback),
 * appending measured Base / localHost APK chooser and SHA-256 verification notes.
 */
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { parseArgs } from 'node:util';

const { values } = parseArgs({
  options: {
    tag: { type: 'string' },
    'base-apk': { type: 'string' },
    'local-apk': { type: 'string', default: '' },
    output: { type: 'string' },
    repo: { type: 'string', default: process.env.GITHUB_REPOSITORY || 'gaofeng21cn/opl-link-android' },
  },
  strict: true,
});

if (!values.tag || !values['base-apk'] || !values.output) {
  console.error('Usage: generate-release-notes.mjs --tag <vX.Y.Z[-beta.N]> --base-apk <path> [--local-apk <path>] --output <path>');
  process.exit(2);
}

const root = process.cwd();

function parseSemverWithPrerelease(tag) {
  const m = /^v(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?$/.exec(tag.trim());
  if (!m) return null;
  return {
    tag: tag.trim(),
    core: [Number(m[1]), Number(m[2]), Number(m[3])],
    pre: m[4] || '',
  };
}

function compareSemver(a, b) {
  for (let i = 0; i < 3; i += 1) {
    if (a.core[i] !== b.core[i]) return a.core[i] - b.core[i];
  }
  if (!a.pre && !b.pre) return 0;
  if (!a.pre) return 1;
  if (!b.pre) return -1;
  return a.pre.localeCompare(b.pre, undefined, { numeric: true });
}

function resolvePreviousTag(currentTag) {
  const cur = parseSemverWithPrerelease(currentTag);
  if (!cur) return '';
  let raw = '';
  try {
    raw = execFileSync('git', ['tag', '-l', 'v*'], { cwd: root, encoding: 'utf8' });
  } catch {
    return '';
  }
  const candidates = raw
    .split(/\r?\n/)
    .map((line) => parseSemverWithPrerelease(line))
    .filter((item) => item && item.tag !== currentTag && compareSemver(item, cur) < 0)
    .sort((a, b) => compareSemver(b, a));
  return candidates[0]?.tag || '';
}

function formatSizeMiB(filePath) {
  if (!filePath || !existsSync(filePath)) return '';
  const bytes = statSync(filePath).size;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

let tempToolchain = '';
function resolveWriterDir() {
  const candidates = [
    process.env.OPL_RELEASE_TOOLCHAIN_DIR ? join(process.env.OPL_RELEASE_TOOLCHAIN_DIR, 'scripts/release-note-writer') : '',
    resolve(root, '.opl-release-toolchain/scripts/release-note-writer'),
    resolve(root, '../opl-release/scripts/release-note-writer'),
    resolve(root, '../../opl-release/scripts/release-note-writer'),
  ].filter(Boolean);
  for (const dir of candidates) {
    if (existsSync(join(dir, 'generate-product-notes.mjs'))) return dir;
  }
  tempToolchain = mkdtempSync(join(tmpdir(), 'opl-release-toolchain-'));
  const owner = process.env.OPL_FAMILY_OWNER || 'gaofeng21cn';
  execFileSync('git', ['clone', '--depth', '1', '--branch', 'v1', `https://github.com/${owner}/opl-release.git`, tempToolchain], {
    stdio: 'ignore',
  });
  return join(tempToolchain, 'scripts/release-note-writer');
}

try {
  if (!process.env.GITHUB_TOKEN) {
    try {
      const ghTok = execFileSync('gh', ['auth', 'token'], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim();
      if (ghTok) process.env.GITHUB_TOKEN = ghTok;
    } catch {
      // Proceed with gateway key or mechanical fallback.
    }
  }

  const writerDir = resolveWriterDir();
  const prevTag = resolvePreviousTag(values.tag);
  const tempOut = mkdtempSync(join(tmpdir(), 'opl-link-notes-'));
  try {
    const highlightsPath = join(tempOut, 'highlights.md');
    const receiptPath = join(tempOut, 'receipt.json');
    const genericPath = join(tempOut, 'generic.md');
    try {
      execFileSync(process.execPath, [join(writerDir, 'writer.mjs'), '--prepare'], { stdio: 'ignore' });
    } catch {
      // Optional bootstrap.
    }
    const args = [
      join(writerDir, 'generate-product-notes.mjs'),
      '--repo-dir', root,
      '--repo', values.repo,
      '--tag', values.tag,
      '--product-name', 'OPL Link Android',
      '--output', genericPath,
      '--sparkle-output', highlightsPath,
      '--receipt-output', receiptPath,
    ];
    if (prevTag) args.push('--previous-tag', prevTag);
    execFileSync(process.execPath, args, { stdio: ['ignore', 'pipe', 'inherit'] });

    const highlights = readFileSync(highlightsPath, 'utf8').trim();
    const baseSize = formatSizeMiB(values['base-apk']);
    const localSize = values['local-apk'] ? formatSizeMiB(values['local-apk']) : '';
    const baseSuffix = baseSize ? '（' + baseSize + '）' : '';
    const localSuffix = localSize ? '（' + localSize + '）' : '';

    const chooserLines = [
      '## 安装包选择与校验',
      '',
      '- **标准伴侣版（推荐大多数手机与平板用户）**：下载 `app-base-release.apk`' + baseSuffix + '，支持通过加密链路连接家中或云端 One Person Lab / Fleet 节点。',
    ];
    if (values['local-apk']) {
      chooserLines.push(
        '- **本机宿主增强版（进阶设备）**：下载 `app-localHost-release.apk`' + localSuffix + '，在标准伴侣能力基础上额外内置本机 Codex Host 运行支持。',
      );
    }
    chooserLines.push(
      '- **签名与完整性核验**：安装或侧载前请对照下方 Assets 中的 `SHA256SUMS.txt` 核验 APK 哈希摘要；覆盖升级时要求与既有维护者签名证书一致。',
    );

    const compareLine = prevTag
      ? '**完整变更记录**：[`' + prevTag + '...' + values.tag + '`](https://github.com/' + values.repo + '/compare/' + prevTag + '...' + values.tag + ')'
      : '**发布版本标签**：[`' + values.tag + '`](https://github.com/' + values.repo + '/releases/tag/' + values.tag + ')';

    const finalNotes = highlights + '\n\n' + chooserLines.join('\n') + '\n\n' + compareLine + '\n';
    const outPath = resolve(values.output);
    mkdirSync(dirname(outPath), { recursive: true });
    writeFileSync(outPath, finalNotes, 'utf8');
  } finally {
    rmSync(tempOut, { recursive: true, force: true });
  }
} finally {
  if (tempToolchain) {
    rmSync(tempToolchain, { recursive: true, force: true });
  }
}
