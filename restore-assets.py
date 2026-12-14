#!/usr/bin/env python3
"""把 assets-base64-*.json 里打包的贴图与 gradle-wrapper.jar 还原到工程对应位置。
用法: 在仓库根目录运行 python3 restore-assets.py
（这些二进制文件因上传通道只收文本而以 base64 形式分卷存放在仓库里。）"""
import json, base64, hashlib, os, sys, glob
ok = 0
for part in sorted(glob.glob('assets-base64-*.json')):
    bundle = json.load(open(part, encoding='utf-8'))
    for path, entry in bundle.items():
        data = base64.b64decode(entry['b64'])
        if hashlib.sha256(data).hexdigest() != entry['sha256']:
            sys.exit(f'校验失败: {path}')
        os.makedirs(os.path.dirname(path), exist_ok=True)
        open(path, 'wb').write(data)
        ok += 1
print(f'已还原 {ok} 个文件，校验全部通过。')
