"""Export repeatable local audit results without user-specific absolute paths."""
from pathlib import Path
from collections import Counter, defaultdict
import sys, re, csv, json, zipfile, html
root=Path(sys.argv[1])
out=root/'report'
out.mkdir(exist_ok=True)
inv=json.loads((root/'inventory.json').read_text(encoding='utf8'))
files=inv['artifacts']
def rows(name):
    with (root/(name+'.tsv')).open(encoding='utf8') as f:
        for line in f:
            yield line.rstrip('\r\n').split('\t')
def label(row):
    base,*nested=row['path'].split('!')
    return '!'.join([Path(base).name,*nested])
def save(name,headers,data):
    with (out/(name+'.csv')).open('w',encoding='utf-8-sig',newline='') as f:
        w=csv.writer(f)
        w.writerow(headers)
        for row in data:
            w.writerow([("'"+x if isinstance(x,str) and x.startswith(('=','+','-','@')) else x) for x in row])
stats={int(i):list(map(int,v)) for i,*v in rows('stats')}
config=json.loads(Path('src/v1_21a/resources/dimparallel_factory.mixins.json').read_text(encoding='utf8'))['mixins']
plugin=Path('src/main/java/cn/disy920/dimparallel_factory/mixin/DimParallelMixinPlugin.java').read_text(encoding='utf8')
gates=dict(re.findall(r'case "(Shared[\w$]+TableMixin)" -> "([^"]+)"',plugin))
markers=Path('src/v1_21a/java/cn/disy920/dimparallel_factory/mixin/SharedTablesMixin.java').read_text(encoding='utf8')
names={c.replace('.', '/'):n for c,n in re.findall(r'targets = "([^"]+)"[^\n]+\nabstract class (Shared[\w$]+TableMixin)',markers)}
patched=defaultdict(list)
evidence=[]
for i,c,n in rows('verified'):
    i=int(i)
    marker=names[c]
    assert marker in config and gates[marker] in files[i]['mods'], (marker,i,files[i]['mods'])
    patched[i].append(c.split('/')[-1])
    evidence.append([i, gates[marker],c,marker,n])
save('patches',['编号','模组','目标类','补丁','ASM 修改点数'],evidence)
other={'offroad':'钻头临时坐标和车轮施力队列','tracks':'履带施力队列','simulated':'磁石临时坐标',
       'railways':'寻路、信号、切换轨道、铺轨与火球临时标志','create_central_kitchen':'Extra Delight 配方缓存集合',
       'aeronautics':'待结晶任务按维度隔离','ftbquests':'背包摘要、延时检查、任务玩家上下文','apothic_attributes':'闪避种子与抽样',
       'ftbultimine':'连锁开采物品和经验按调用隔离，保护玩家数据、冷却与伐木记录',
       'fastleafdecay':'落叶更新入队','simpletomb':'玩家最近墓地索引','framework':'待同步实体集合',
       'modernfix':'蝙蝠日期缓存成对读写，仅限相应优化已生效时',
       'bakeries':'按维度保存发酵箱温度偏移','netmusic':'完整构建后发布歌单','immersive_furniture':'家具资源请求去重',
       'create_power_loader':'卸载队列在维度结束后处理','curios':'末影人面具读取快照',
       'create':'钻头刷石临时世界、伸缩手臂伤害上下文','carpet':'刷怪状态、计数、动态维度历史与性能计数',
       'c6c':'装配掉落物拦截仅限当前搬运','createpropulsion':'中继更新标志','createlazytick':'配方命中与结果读取保持一致',
       'create_pattern_schematics':'图纸加载期间的物品与结构模板','serverwarashi':'采样栈只接收所属线程的事件',
       'hotbath':'钓鱼位置按玩家和维度区分','sablecleanup':'按维度接收并原子取出待登记的创建者'}
for r in files:
    for mid in r['mods']:
        if mid in other: patched[r['index']].append(other[mid])
counts=defaultdict(Counter)
symbols=defaultdict(Counter)
def sites():
    for i,g,k,key,name,line,op,lock,typ,path in rows('sites'):
        i=int(i)
        if op=='next' and 'Random' not in typ: g='iterator'
        if k=='wait' and op=='get' and 'Future' not in key: g='name-match'
        if g=='candidate':
            counts[i][k]+=1
            if k in ('global','store'):
                symbols[i][key.split('/')[-1]]+=1
        yield [i,g,k,key,name,line,op,lock,typ,path]
save('sites',['编号','初筛分类','访问类型','字段或类','调用方法','行号','操作','方法锁或监视器提示','可能的实现','静态路径示例'],sites())
# Self-typed static references are only hints. DEFAULT and EMPTY may be sentinels.
singletons=defaultdict(set)
for i,key,flags,desc in rows('fields'):
    owner,field=key.rsplit('.',1)
    if flags!='init' and int(flags)&8 and desc=='L'+owner+';':
        singletons[i,owner].add(field)
instances=[]
waits=[]
for i,g,k,key,name,line,op,lock,typ,path in sites():
    owner=key.rsplit('.',1)[0]
    if g=='candidate' and k=='wait':
        waits.append([i,key,name,line,op,path])
    if k=='instance' and (str(i),owner) in singletons and g in ('candidate','unresolved'):
        instances.append([i,g,','.join(sorted(singletons[str(i),owner])),key,name,line,op,lock,typ,path])
save('singletons',['编号','初筛分类','同类静态引用','实例字段','调用方法','行号','操作','方法锁或监视器提示','可能的实现','静态路径示例'],instances)
save('waits',['编号','等待对象','调用方法','行号','操作','静态路径示例'],waits)
jarrows=[]
notes=json.loads(Path(__file__).with_name("review.json").read_text(encoding="utf8"))
assessments={sha:(entry['category'],entry['reason']) for entry in notes for sha in entry['sha256']}
pack=[r for r in files if r['kind']=='pack']
for r in files:
    i=r['index']
    nc,nm,errors,flow=stats.get(i,(0,0,1,0))
    issues=errors+flow+int(nc!=r['classes'])
    info='、'.join(patched.get(i,()))
    category='解析需复核' if issues else '已加针对性补丁' if info else '无类文件' if not nc else '存在静态写入线索' if symbols[i] else '其余已扫描'
    if info:
        review=('定向保护', '仅覆盖本行列出的路径。其余静态线索及模组互调仍需验证。')
    elif symbols[i]:
        review=assessments.get(r['sha256'], ('待核查','无本文件哈希对应的人工分组。'))
    elif nc:
        review=('无静态写候选','所选入口下未筛到此类写入。实例、等待、原生和间接访问另计。')
    else:
        review=('无类文件','此层没有 Java 字节码。内嵌归档单独列出。')
    jarrows.append([i,category,{'pack':'整合包','server':'服务端实包','cache':'Connector 缓存','candidate':'本地候选'}[r['kind']],
        '内嵌' if '!' in r['path'] else '外层',', '.join(k+' '+v for k,v in r['mods'].items()),label(r),
        nc,nm,counts[i]['global'],counts[i]['store'],counts[i]['instance'],counts[i]['wait'],r['native'],issues,
        info,'、'.join(k for k,_ in symbols[i].most_common(8)),r['sha256'],*review])
headers=['编号','标记','来源','层级','模组和版本','归档','类','方法','静态对象操作','静态赋值','实例线索','等待线索','原生库','解析问题','本轮补丁目标','静态线索前八项','SHA-256']
headers+=['复核分组','依据与边界']
print('review',Counter(r[17] for r in jarrows))
save('archives',headers,jarrows)
server=[]
for s in inv['server']:
    ids=s['matches']
    src=files[ids[0]]['kind'] if ids else None
    status={'pack':'整合包匹配','candidate':'仅本地候选','server':'服务端目录匹配'}.get(src,'仅 ID 匹配' if s['ids'] else '无本地匹配')
    server.append([s['id'],s['version'],s['file'],status,', '.join(map(str,ids or s['ids'])), '、'.join(label(files[i]) for i in (ids or s['ids']))])
sh=['服务端模组','报告版本','报告文件名','匹配情况','本地编号','本地文件']
save('server',sh,server)
total=lambda col:sum(jarrows[r['index']][col] for r in pack)
print('pack',len(pack),'class',total(6),'methods',total(7),'issues',total(13),'native',total(12))
print(Counter(r[3] for r in server),Counter(r[1] for r in jarrows))
print('targeted',len(patched),'ids',sorted({k for i in patched for k in files[i]['mods']}))
def table(h,data,cols):
    def esc(x):return html.escape(str(x))
    return '<table><thead><tr>'+''.join('<th>'+esc(h[c])+'</th>' for c in cols)+'</tr></thead><tbody>'+''.join(
        '<tr>'+''.join('<td>'+esc(s[c])+'</td>' for c in cols)+'</tr>' for s in data)+'</tbody></table>'
summary=f'''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Parallel Factory Dimension · 并发检查</title>
<style>
body{{background:#f5f6f2;color:#172e32;margin:0;font:15px/1.65 system-ui,sans-serif}}main{{max-width:1350px;margin:auto;padding:3vw}}
b,small{{color:#006759}}h1{{letter-spacing:.03em}}section{{max-height:65vh;overflow:auto;background:white;border:1px solid #cfdad3}}
table{{width:100%;border-collapse:collapse;text-align:left;font-size:14px}}td,th{{padding:10px 14px;border-bottom:1px solid #e2e9e5;vertical-align:top;min-width:48px}}th{{position:sticky;top:0;color:white;background:#214941;white-space:nowrap}}
td{{overflow-wrap:anywhere}}td:nth-child(2){{min-width:105px}}tr:hover{{background:#e6f5ec}}input{{padding:11px;font:inherit;width:min(95%,540px);border:1px solid #346b5f;border-radius:6px}}
details{{padding:10px 0}}summary{{font-weight:bold;cursor:pointer}}span{{color:#755132}}p{{max-width:1000px}}
</style><main><small>PARALLEL FACTORY DIMENSION　/　NEOFORGE 1.21.1</small>
<h1>整合包并发检查</h1>
<p><b>{len(pack)} 份整合包归档　·　{total(6):,} 个类　·　{total(7):,} 个方法　·　{total(13)} 项解析问题</b></p>
<p>整合包统计包含内嵌依赖和重复打包的类。另有 {len(files)-len(pack)} 份本地对照归档。服务端匹配按报告 ID 和版本进行，报告截断的字段按前缀比对，未校验服务端文件哈希。Create 的 axisfix 构建与普通版需要区分。</p>
<p>静态线索来自可能的事件、注入及 tick 调用链。计数涵盖初始化、客户端误命中以及已有其他保护的路径。补丁标记只覆盖列出的目标。缺少命中不能证明安全。原生库、运行时脚本和反射调用仍需单独验证。</p>
<input placeholder="输入模组名、文件名、类名或标记筛选" aria-label="筛选" oninput="filterRows(this.value)"><p id="count"></p>
<h2>归档与补丁</h2><section>{table(headers,sorted(jarrows,key=lambda r:(not r[14],-r[8],r[0])),[0,17,2,4,5,8,14,15,18])}</section>
<p>可另查 <a href="singletons.csv">单例对象写入</a> 与 <a href="waits.csv">等待调用</a>。这两份清单保留静态命中的原始字段和入口，未确认的路径仍需对应配置与运行证据。</p>
<h2>服务端报告核对</h2><section>{table(sh,sorted(server,key=lambda r:'匹配' in r[3] and not r[3].startswith(('无','仅'))),range(6))}</section>
<p>完整字段、哈希和静态调用示例见同包 CSV。编号对应 archives.csv 的第一列。sites.csv 的 candidate 表示需要核查，guard 与 primitive 表示发现保护迹象，unresolved 表示没有连到预设入口，iterator 表示迭代器线索。</p></main>
<script>function filterRows(q){{let n=0;for(const r of document.querySelectorAll('tbody tr')){{r.hidden=!r.textContent.toLowerCase().includes(q.trim().toLowerCase());if(!r.hidden)n++}}document.getElementById('count').textContent='两表共匹配 '+n+' 行'}}filterRows('')</script></html>'''
(out/'index.html').write_text(summary,encoding='utf8')
with zipfile.ZipFile(root/'concurrency-audit.zip','w',zipfile.ZIP_DEFLATED) as z:
    for f in ('index.html','archives.csv','server.csv','patches.csv','sites.csv'):
        z.write(out/f,f)
