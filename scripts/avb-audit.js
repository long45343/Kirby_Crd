#!/usr/bin/env node
/**
 * avb-audit.js — Y700 (TB321FU / kirby) 刷机包 AVB 静态与全链审计
 *
 * 相比旧版重点补全：
 *   1. 链公钥核对（拦 --chain_partition 误传 .pem 私钥导致存入文件哈希）
 *   2. 强制覆盖包含 pvmfw 在内的 11 个非链式分区描述符
 *   3. 强制校验 vbmeta / vbmeta_system 为 65536 字节（--no-pad-check 可跳过）
 *   4. 校验 init_boot 大小为 8388608 字节、算法 NONE、回滚下限且保留 com.android.build.init_boot.* 属性
 *   5. 区分 184 (1770249600) 与 298 (1775347200) RPMB 下限（--floor-profile 184|298，覆盖 vbmeta/vbmeta_system/boot/init_boot）
 *   6. 支持 --small-bundle 模式（仅审计 ~340MB 小分区包，不误要求独立 system/vendor 大镜像）
 *   7. --deep 同时捕获 stdout 与 stderr，逐项核对 vbmeta/链分区及全部期望分区的 "Successfully verified"
 *
 * 用法：
 *   node avb-audit.js --dir <包目录> [--avbtool <avbtool.py>]
 *                     [--floor-profile 184|298] [--floor-top N] [--floor-boot N]
 *                     [--floor-init-boot N] [--floor-vbmeta-system N]
 *                     [--expect-pubkey-top SHA1] [--expect-pubkey-system SHA1]
 *                     [--small-bundle] [--no-pad-check] [--deep] [--json]
 *
 * 退出码：0 全部通过；1 存在失败项；2 参数或环境错误。
 */

'use strict';

const fs = require('fs');
const path = require('path');
const { spawnSync } = require('child_process');

const DEFAULT_EXPECT = [
  'pvmfw', 'dtbo', 'init_boot', 'vendor_boot',
  'odm', 'system_dlkm', 'vendor', 'vendor_dlkm',
  'product', 'system', 'system_ext',
];

const FLOOR_184 = 1770249600;
const FLOOR_298 = 1775347200;

function parseArgs(argv) {
  const a = {
    dir: '.',
    avbtool: process.env.AVBPATH || 'avbtool.py',
    python: process.env.PYTHON || (process.platform === 'win32' ? 'python' : 'python3'),
    expect: DEFAULT_EXPECT,
    floorTop: FLOOR_184,
    floorBoot: FLOOR_184,
    floorInitBoot: FLOOR_184,
    floorRecovery: 1,
    floorVbmetaSystem: FLOOR_184,
    expectPubkeyTop: null,
    expectPubkeySystem: null,
    padCheck: true,
    smallBundle: false,
    deep: false,
    json: false,
  };
  for (let i = 2; i < argv.length; i++) {
    const k = argv[i];
    const v = () => {
      if (i + 1 >= argv.length) {
        console.error(`参数缺少值: ${k}`);
        process.exit(2);
      }
      return argv[++i];
    };
    switch (k) {
      case '--dir': a.dir = v(); break;
      case '--avbtool': a.avbtool = v(); break;
      case '--python': a.python = v(); break;
      case '--vbmeta': a.vbmeta = v(); break;
      case '--vbmeta-system': a.vbmetaSystem = v(); break;
      case '--expect': a.expect = v().split(',').map(s => s.trim()).filter(Boolean); break;
      case '--floor-profile': {
        const p = v();
        if (p === '184') {
          a.floorTop = FLOOR_184;
          a.floorBoot = FLOOR_184;
          a.floorInitBoot = FLOOR_184;
          a.floorVbmetaSystem = FLOOR_184;
        } else if (p === '298') {
          a.floorTop = FLOOR_298;
          a.floorBoot = FLOOR_298;
          a.floorInitBoot = FLOOR_298;
          a.floorVbmetaSystem = FLOOR_298;
        } else {
          console.error(`未知 --floor-profile: ${p} (仅支持 184 或 298)`);
          process.exit(2);
        }
        break;
      }
      case '--floor-top': a.floorTop = Number(v()); break;
      case '--floor-boot': a.floorBoot = Number(v()); break;
      case '--floor-init-boot': a.floorInitBoot = Number(v()); break;
      case '--floor-recovery': a.floorRecovery = Number(v()); break;
      case '--floor-vbmeta-system': a.floorVbmetaSystem = Number(v()); break;
      case '--expect-pubkey-top': a.expectPubkeyTop = v().toLowerCase(); break;
      case '--expect-pubkey-system': a.expectPubkeySystem = v().toLowerCase(); break;
      case '--small-bundle': a.smallBundle = true; break;
      case '--no-pad-check': a.padCheck = false; break;
      case '--deep': a.deep = true; break;
      case '--json': a.json = true; break;
      case '-h': case '--help':
        console.log(fs.readFileSync(__filename, 'utf8').split('*/')[0]);
        process.exit(0);
      default:
        console.error(`未知参数: ${k}`);
        process.exit(2);
    }
  }
  return a;
}

function runAvbtool(a, args) {
  const res = spawnSync(a.python, [a.avbtool, ...args], { encoding: 'utf8' });
  const combined = `${res.stdout || ''}\n${res.stderr || ''}`.trim();
  if (res.error) throw res.error;
  if (res.status !== 0) {
    const err = new Error(combined || `avbtool exited with code ${res.status}`);
    err.output = combined;
    throw err;
  }
  return combined;
}

function parseInfo(text) {
  const lines = text.split(/\r?\n/);
  const head = {};
  const props = {};
  let i = 0;
  for (; i < lines.length; i++) {
    if (/^\s*Descriptors:/.test(lines[i])) break;
    const m = (re) => { const r = lines[i].match(re); return r ? r[1].trim() : null; };
    head.pubkey ??= m(/Public key \(sha1\):\s+([0-9a-fA-F]{40})/);
    head.algorithm ??= m(/^Algorithm:\s+(\S+)/);
    head.rollbackIndex ??= m(/^Rollback Index:\s+(\d+)/);
    head.flags ??= m(/^Flags:\s+(\d+)/);
    head.rollbackLocation ??= m(/^Rollback Index Location:\s+(\d+)/);
  }

  const descs = [];
  let cur = null;
  for (; i < lines.length; i++) {
    const line = lines[i];
    let m;
    if ((m = line.match(/^\s{4}(Chain Partition|Hash|Hashtree) descriptor:\s*$/))) {
      cur = { type: m[1], name: null, key: null, imageSize: null, rollbackLoc: null };
      descs.push(cur);
      continue;
    }
    if ((m = line.match(/^\s{4}Prop:\s+(\S+)\s+->\s+'([^']*)'/))) {
      props[m[1]] = m[2];
      cur = null;
      continue;
    }
    if (!cur) continue;
    let r;
    if ((r = line.match(/^\s+Partition Name:\s+(\S+)/))) cur.name = r[1];
    else if ((r = line.match(/^\s+Public key \(sha1\):\s+([0-9a-fA-F]{40})/))) cur.key = r[1].toLowerCase();
    else if ((r = line.match(/^\s+Image Size:\s+(\d+)/))) cur.imageSize = Number(r[1]);
    else if ((r = line.match(/^\s+Rollback Index Location:\s+(\d+)/))) cur.rollbackLoc = Number(r[1]);
  }
  return { head, descs, props };
}

function pickFiles(a) {
  const files = fs.readdirSync(a.dir).filter(f => /\.img$/i.test(f));
  const isSystem = f => /^vbmeta[_-]?system/i.test(f);
  const isTop = f => /^vbmeta/i.test(f) && !isSystem(f);

  const resolve = (explicit, predicate, canonical) => {
    if (explicit) {
      const p = path.resolve(a.dir, explicit);
      if (!fs.existsSync(p)) { console.error(`找不到文件: ${p}`); process.exit(2); }
      return p;
    }
    const cands = files.filter(predicate);
    if (cands.length === 0) return null;
    const exact = cands.find(f => f.toLowerCase() === canonical);
    if (exact) return path.join(a.dir, exact);
    if (cands.length === 1) return path.join(a.dir, cands[0]);
    console.error('目录里有多个候选，请用参数指定：');
    cands.forEach(c => console.error(`  ${c}`));
    process.exit(2);
  };

  return {
    vbmeta: resolve(a.vbmeta, isTop, 'vbmeta.img'),
    vbmetaSystem: resolve(a.vbmetaSystem, isSystem, 'vbmeta_system.img'),
  };
}

function main() {
  const a = parseArgs(process.argv);
  if (!fs.existsSync(a.dir)) { console.error(`目录不存在: ${a.dir}`); process.exit(2); }
  if (!fs.existsSync(a.avbtool)) {
    console.error(`找不到 avbtool.py: ${a.avbtool}\n用 --avbtool 指定，或设环境变量 AVBPATH。`);
    process.exit(2);
  }

  const { vbmeta, vbmetaSystem } = pickFiles(a);
  if (!vbmeta) { console.error('目录里找不到顶层 vbmeta*.img'); process.exit(2); }
  if (!vbmetaSystem) { console.error('目录里找不到 vbmeta_system*.img'); process.exit(2); }

  const fails = [];
  const warns = [];
  const rows = [];

  const readOne = (p, label) => {
    const info = parseInfo(runAvbtool(a, ['info_image', '--image', p]));
    const sz = fs.statSync(p).size;
    rows.push({
      label,
      file: path.basename(p),
      size: sz,
      algorithm: info.head.algorithm,
      pubkey: info.head.pubkey,
      rollbackIndex: Number(info.head.rollbackIndex ?? -1),
      flags: Number(info.head.flags ?? -1),
      descs: info.descs,
    });
    return { info, size: sz };
  };

  const top = readOne(vbmeta, 'vbmeta');
  const sys = readOne(vbmetaSystem, 'vbmeta_system');

  // 1. 补零长度与签名算法/公钥检查 (65536 bytes)
  if (a.padCheck) {
    if (top.size !== 65536) fails.push(`vbmeta 大小 ${top.size} != 65536（未补零填充，尾部可能残留旧数据）`);
    if (sys.size !== 65536) fails.push(`vbmeta_system 大小 ${sys.size} != 65536（未补零填充）`);
  }
  if (!top.info.head.algorithm || top.info.head.algorithm === 'NONE') {
    fails.push(`vbmeta 算法异常: ${top.info.head.algorithm || '(空)'}`);
  }
  if (!sys.info.head.algorithm || sys.info.head.algorithm === 'NONE') {
    fails.push(`vbmeta_system 算法异常: ${sys.info.head.algorithm || '(空)'}`);
  }
  if (a.expectPubkeyTop && (top.info.head.pubkey || '').toLowerCase() !== a.expectPubkeyTop) {
    fails.push(`vbmeta 公钥不符：实际 ${top.info.head.pubkey || '-'} != 期望 ${a.expectPubkeyTop}`);
  }
  if (a.expectPubkeySystem && (sys.info.head.pubkey || '').toLowerCase() !== a.expectPubkeySystem) {
    fails.push(`vbmeta_system 公钥不符：实际 ${sys.info.head.pubkey || '-'} != 期望 ${a.expectPubkeySystem}`);
  }

  // 2. 链公钥 & 链 location 检查（缓存子镜像 info_image 避免重复调用）
  const expectedLoc = { recovery: 1, vbmeta_system: 2, boot: 3 };
  const chainChecks = [];
  const childInfoCache = new Map();
  for (const d of top.info.descs.filter(x => x.type === 'Chain Partition')) {
    if (expectedLoc[d.name] !== undefined && d.rollbackLoc !== expectedLoc[d.name]) {
      fails.push(`链 ${d.name} 回滚位置 ${d.rollbackLoc} != 期望 ${expectedLoc[d.name]}`);
    }
    const imgPath = d.name === 'vbmeta_system' ? vbmetaSystem : path.join(a.dir, `${d.name}.img`);
    if (!fs.existsSync(imgPath)) {
      warns.push(`链 ${d.name}: 缺少 ${path.basename(imgPath)}，跳过公钥核对`);
      chainChecks.push({ name: d.name, declared: d.key, actual: null, ok: null });
      continue;
    }
    const child = d.name === 'vbmeta_system'
      ? sys.info
      : parseInfo(runAvbtool(a, ['info_image', '--image', imgPath]));
    childInfoCache.set(d.name, child);
    const actual = (child.head.pubkey || '').toLowerCase();
    const ok = actual === d.key;
    chainChecks.push({ name: d.name, declared: d.key, actual, ok });
    if (!ok) {
      fails.push(`链 ${d.name} 公钥不符：vbmeta 写 ${d.key}，实际镜像公钥是 ${actual}（检查是否误传 .pem）`);
    }
  }

  // 3. 描述符覆盖检查
  const covered = new Set();
  for (const d of [...top.info.descs, ...sys.info.descs]) {
    if (d.type !== 'Chain Partition' && d.name) covered.add(d.name);
  }
  const missing = a.expect.filter(p => !covered.has(p));
  if (missing.length) {
    fails.push(`描述符缺失：${missing.join(', ')}（如漏掉 pvmfw 会开机爆红且 verify_image 查不出）`);
  }
  const extra = [...covered].filter(p => !a.expect.includes(p));

  // 4. init_boot 专项合规检查
  const initBootPath = path.join(a.dir, 'init_boot.img');
  let initBootInfo = null;
  if (fs.existsSync(initBootPath)) {
    const ibSize = fs.statSync(initBootPath).size;
    if (ibSize !== 8388608) fails.push(`init_boot.img 大小 ${ibSize} != 8388608`);
    initBootInfo = parseInfo(runAvbtool(a, ['info_image', '--image', initBootPath]));
    if (initBootInfo.head.algorithm !== 'NONE') fails.push(`init_boot.img 算法为 ${initBootInfo.head.algorithm}，应为 NONE`);
    const hasBuildProp = Object.keys(initBootInfo.props).some(k => k.startsWith('com.android.build.init_boot.'));
    if (!hasBuildProp) warns.push('init_boot.img 未检测到 com.android.build.init_boot.* 属性，若重签丢失建议从原版回填');
  } else {
    warns.push('目录中无 init_boot.img，跳过 init_boot 合规检查');
  }

  // 5. 回滚索引检查（含顶层 vbmeta、vbmeta_system、链分区及 init_boot）
  const rollbackChecks = [
    { label: 'vbmeta', actual: Number(top.info.head.rollbackIndex), floor: a.floorTop },
    { label: 'vbmeta_system', actual: Number(sys.info.head.rollbackIndex), floor: a.floorVbmetaSystem },
  ];
  for (const d of top.info.descs.filter(x => x.type === 'Chain Partition')) {
    if (d.name === 'vbmeta_system') continue;
    const child = childInfoCache.get(d.name);
    if (!child) continue;
    const floor = d.name === 'boot' ? a.floorBoot : d.name === 'recovery' ? a.floorRecovery : null;
    if (floor !== null) rollbackChecks.push({ label: d.name, actual: Number(child.head.rollbackIndex), floor });
  }
  if (initBootInfo) {
    rollbackChecks.push({ label: 'init_boot', actual: Number(initBootInfo.head.rollbackIndex), floor: a.floorInitBoot });
  }
  for (const r of rollbackChecks) {
    if (Number.isFinite(r.floor) && r.actual < r.floor) {
      fails.push(`${r.label} 回滚索引 ${r.actual} < 下限 ${r.floor}，锁 BL 会被硬件拒绝引导`);
    }
  }

  // 6. Flags 必须为 0
  for (const [label, h] of [['vbmeta', top.info.head], ['vbmeta_system', sys.info.head]]) {
    if (Number(h.flags) !== 0) fails.push(`${label} Flags=${h.flags}，锁 BL 必须为 0`);
  }

  // 7. 深校验
  let deepOk = null;
  let deepCount = 0;
  if (a.deep) {
    if (a.smallBundle) {
      warns.push('指定了 --small-bundle，跳过需要全量 7 逻辑分区散包的 --deep 全链 verify_image');
    } else {
      try {
        const out = runAvbtool(a, ['verify_image', '--image', vbmeta, '--follow_chain_partitions']);
        const verifiedLines = out.split(/\r?\n/).filter(l => l.includes('Successfully verified'));
        deepCount = verifiedLines.length;
        const verifiedParts = new Set();
        for (const line of verifiedLines) {
          const pm = line.match(/^\s*([a-z0-9_]+):\s+Successfully verified\b/i);
          if (pm) verifiedParts.add(pm[1]);
        }
        const expectedVerified = [...new Set([
          'vbmeta',
          ...a.expect,
          ...top.info.descs
            .filter(x => x.type === 'Chain Partition' && x.name && x.name !== 'vbmeta_system')
            .map(x => x.name),
        ])];
        const missingVerified = expectedVerified.filter(p => !verifiedParts.has(p));
        const hasVbmetaSysStruct = verifiedLines.some(l => l.includes('vbmeta_system'));
        if (!hasVbmetaSysStruct) missingVerified.push('vbmeta_system');
        deepOk = missingVerified.length === 0;
        if (!deepOk) {
          fails.push(`verify_image 漏验项：${missingVerified.join(', ')}（共通过 ${deepCount} 条）`);
        }
      } catch (e) {
        deepOk = false;
        fails.push(`verify_image 失败：${(e.output || e.message).trim()}`);
      }
    }
  }

  if (a.json) {
    console.log(JSON.stringify({ rows, chainChecks, missing, extra, rollbackChecks, deepOk, deepCount, fails, warns }, null, 2));
  } else {
    console.log('=== 镜像头 ===');
    for (const r of rows) {
      console.log(`${r.label.padEnd(14)} ${r.file}`);
      console.log(`  大小 ${r.size}  算法 ${r.algorithm}  公钥 ${r.pubkey}  回滚 ${r.rollbackIndex}  Flags ${r.flags}`);
    }
    console.log('\n=== 链公钥核对 ===');
    for (const c of chainChecks) {
      const mark = c.ok === null ? 'SKIP' : c.ok ? 'OK  ' : 'FAIL';
      console.log(`${mark}  ${c.name.padEnd(14)} 声明 ${c.declared}  实际 ${c.actual ?? '-'}`);
    }
    console.log('\n=== 描述符覆盖 ===');
    console.log(`已登记: ${[...covered].join(', ') || '(空)'}`);
    if (missing.length) console.log(`缺失  : ${missing.join(', ')}`);
    if (extra.length) console.log(`额外  : ${extra.join(', ')}`);
    console.log('\n=== 回滚索引 ===');
    for (const r of rollbackChecks) {
      const ok = !Number.isFinite(r.floor) || r.actual >= r.floor;
      console.log(`${ok ? 'OK  ' : 'FAIL'}  ${r.label.padEnd(14)} 实际 ${r.actual}  下限 ${r.floor}`);
    }
    if (a.deep && !a.smallBundle) {
      console.log(`\n=== 深校验 ===\n${deepOk ? `OK   全链 verify_image 通过（${deepCount} 项）` : 'FAIL 见下'}`);
    }
    console.log('\n=== 结论 ===');
    warns.forEach(w => console.log(`WARN  ${w}`));
    if (fails.length === 0) console.log('PASS  全部检查通过');
    else fails.forEach(f => console.log(`FAIL  ${f}`));
  }

  process.exit(fails.length ? 1 : 0);
}

main();
