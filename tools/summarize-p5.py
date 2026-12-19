import csv,sys,statistics as st,re,math,json,zipfile
from pathlib import Path
root=Path(sys.argv[1])
def pct(a,p):
 return sorted(a)[max(0,math.ceil(len(a)*p)-1)] if a else None
def write(name,rows):
 if not rows:return
 with open(root/name,'w',encoding='utf-8-sig',newline='') as f:
  w=csv.DictWriter(f,fieldnames=list(dict.fromkeys(k for r in rows for k in r)))
  w.writeheader()
  for row in rows:w.writerow({k:(round(x,4) if type(x)==float else x) for k,x in row.items()})
runs=[]; stages=[]
for d in sorted(root.glob('*-*-*')):
 if d.name in ['500-1-old','500-1-new'] and (root/'500-4-new/bench.csv').exists(): continue
 if not (d/'bench.csv').exists():continue
 n,trial,v=d.name.split('-')
 log=(d/'log.txt').read_text(errors='replace')
 data=list(csv.DictReader(open(d/'bench.csv')))
 rows={i:[r for r in data if int(r['stage'])==i] for i in range(15)}
 g=re.findall(r'first-frame load=\d+ operation=open-\S+ drawCpuMs=([\d.]+) untilFirstDrawMs=([\d.]+)',log)
 geom=re.findall(r'prepared load=\d+ operation=open-\S+ chapter=\S+ nodes=(\d+) edges=(\d+) graphMs=([\d.]+)',log)
 meta=re.findall(r'first commit path=screens/quest_log.html generation=\d+ elements=(\d+) total=(\d+)ms',log)
 if len(g)!=2 or not meta:print('CHECK',d,len(g),meta);continue
 item={'tasks':int(n),'trial':int(trial),'version':v}
 counts=re.findall(r'Open source=bench .*?entries=(\d+)',log)
 binds=lambda i:[float(x) for x in re.findall('^BIND '+str(i)+r' ([\d.]+)',log,re.M)]
 run=dict(item,entries=int(counts[0]),elements=int(meta[0][0]),layout=int(meta[0][1]),cold=float(rows[2][0]['frame']),warm=float(rows[13][0]['frame']),collapse=binds(3)[0],expand=binds(4)[0],select=st.median(binds(8)),selections=len(binds(8)),nodes=int(geom[0][0]),edges=int(geom[0][1]),graphCold=float(g[0][1]),graphWarm=float(g[1][1]),graphPrepare=float(geom[0][2]),graphReprepare=float(geom[1][2]))
 for i,label,lo,hi in [(1,'world',1000,5000),(2,'idle',10000,34000),(3,'collapsed',1500,4500),(4,'expanded',1500,4500),(5,'down',100,5100),(6,'up',100,5100),(7,'hover',500,4000),(8,'switch',0,600000),(9,'graph',1500,4500),(14,'closed',1000,5000)]:
  b=[r for r in rows[i] if (lo==0 or int(r['ms'])-float(r['frame'])>=lo) and int(r['ms'])<=hi]
  if not b:continue
  f=[float(r['frame']) for r in b]
  c=[float(r['capture']) for r in b if float(r['capture'])]
  m=dict(item,stage=label,frames=len(b),seconds=sum(f)/1000,fps=1000/st.mean(f),median=st.median(f),p95=pct(f,.95),p99=pct(f,.99),worst=max(f),over16=100*sum(t>16.67 for t in f)/len(f),over50=sum(t>50 for t in f),MiBsec=sum(int(r['allocated']) for r in b)*1000/sum(f)/1048576,captures=len(c),capture50=pct(c,.5),capture95=pct(c,.95),targets=max(int(r['rows']) for r in b),extent=max(float(r['range']) for r in b),lastScroll=float(rows[i][-1]['scroll']))
  m['KiBframe']=m['MiBsec']*1024/m['fps']
  stages.append(m)
  for k in ('KiBframe','fps','p95','p99','over50','over16','MiBsec','capture50','capture95','seconds','targets','extent','lastScroll'):
   run[label+'_'+k]=m[k]
 run['selectMax']=max(binds(8))
 run['selectActions']=sum(int(r['action'])>0 for r in rows[8])
 run['switchMiB']=sum(int(r['allocated']) for r in rows[8])/1048576
 run['openMiB']=int(rows[2][0]['allocated'])/1048576
 run['graphDraw']=float(g[0][0])
 run['idleLast20']=sum(1 for r in rows[2] if int(r['ms'])-float(r['frame'])>=14000 and int(r['ms'])<=34000)/20
 runs.append(run)
 if False: print(d.name,run['entries'],run['selections'],run['edges'],*[round(run.get(k) or 0,2) for k in ('cold','idle_fps','idle_seconds','idle_capture50','down_fps','down_lastScroll','up_lastScroll','graphCold','graphWarm')])
write('runs.csv',runs);write('stages.csv',stages)
summary=[]
for n in [100,500,1000,2000,0]:
 for v in ['old','new']:
  sub=[r for r in runs if r['tasks']==n and r['version']==v]
  if not sub:continue
  result=dict(tasks=n,version=v,rounds=len(sub))
  for k in runs[0]:
   if k in item:continue
   a=[r.get(k) for r in sub if r.get(k)!=None]
   result[k]=st.median(a) if a else None
  summary.append(result)
write('summary.csv',summary)
assert len(runs)==30 and len(summary)==10
assert all(r['rounds']==3 for r in summary)
assert all(r['selections']==10 and r['selectActions']==10 and r['idle_seconds']>23 for r in runs)
for n in (100,500,1000,2000,0):
 batch=[r for r in runs if r['tasks']==n]
 for k in ('entries','nodes','edges','idle_extent'):
  assert len(set(x[k] for x in batch))==1,(k,n)
assert all(r['tasks']==0 or (r['entries']==r['tasks'] and r['edges']==108 and r['nodes']==100) for r in runs)
lines=['# P5　Porthole Quest 客户端性能对照','',
'对照版本为 51e4c41 与 codex/quest-performance 的 P4 未提交源码快照。两者均从同一基线派生，不含主目录未提交的排序编辑器。每组每版使用 3 个独立客户端进程，合计 30 次有效运行。以下均为三轮中位数，表格从左到右为旧版 → P4。','','## 测试设计','',
'- Minecraft 1.21.1、NeoForge 21.1.256、FTB Quests 2101.1.27、Java 21、RTX 5060 Laptop。开发环境离线启动，Java 堆 2～5 GiB，1280×720，GUI 2，视距 4，关闭垂直同步。相同单人存档副本，ALL 筛选，全展开，P4 默认 CHAPTER。按轮次和规模交替先后顺序。未锁定机器功耗或后台负载。',
'- 合成数据每章 100 项、勾选任务、经验奖励、单行描述。链式依赖上每 10 个节点增加一个跨 5 项的前置，共 108 条边。任务标题在后 10 章更长，存在换行。另用本地项目 13 章、109 任务定义，角色可见 9 章 71 个入口。它没有包含第三方整合包的全部模组。',
'- 首开、重开取触发操作到下一次 RenderFrameEvent.Post 的帧间隔，含当帧其他工作。重开恢复原页面。绑定耗时指 bindCurrentDocument 方法，详情每轮依次选择 10 项，按轮先取中位数，操作由测试驱动直接调用界面方法。每轮真实冷启动 JVM，未清空系统文件缓存。',
'- 静置在打开请求后第 10～34 秒取样，避开旧版长达数秒的首开。按总帧数除以采样时长计算 FPS。P95、P99 为每轮帧时间的最近秩分位数再取三轮中位数。滚动用 5 秒遍历全列表，取 0.1～5.1 秒，按相同规模比较。悬停通过注入渲染鼠标坐标模拟。关闭后样本仅 4 秒。','- 全部数据均来自客户端主线程。分配为 ThreadMXBean 采集的新分配字节，含埋点与世界渲染，不能用来推断常驻内存或 GC 停顿。capture 只测桥接读取，P4 按需读取的额外页面工作由帧时间覆盖。',
'- 第一对 500 任务测试出现最后一次详情重建和开图重叠，已将两版同时剔除，修正阶段切换条件后补跑。有效轮次为 2、3、4。其余组均取 1、2、3。','']
def table(title,fields):
 lines.extend(['## '+title,'','| 规模 | '+' | '.join(x[1] for x in fields)+' |','|---|'+'---:|'*len(fields)])
 for a,b in zip(summary[::2],summary[1::2]):
  label=str(a['tasks'] or '项目样本')
  cells=[f"{a[k]:.{p}f} → {b[k]:.{p}f}" for k,name,p in fields]
  lines.append('| '+label+' | '+' | '.join(cells)+' |')
 lines.append('')
lines.extend(['## 结论与待验证项','','- 2,000 项首次打开约 6.89 秒 → 0.41 秒，详情绑定约 8.16 秒 → 29 毫秒。快速下滚 P95 仍约 45 毫秒。建议优先分析窗口换行、DOM 绑定与布局提交。','- 项目样本详情绑定约 62 → 21 毫秒，8 节点小图重开反而从约 24 增至 31 毫秒；图内静置 FPS 从 146 降至 134。合成 100 项也出现图内静置帧率下降，需单独复测。','- 2,000 项静置时渲染线程每帧分配从约 1,734 降至 569 KiB，因帧率上升每秒分配约 101 → 124 MiB。后续可在固定帧率下核对 GC 与占用。','- 关书后 FPS 短样本有升有降，无法据此确认有无持续性的世界渲染开销。未执行 Forge 迁移、多人测试或极密依赖图压力测试。',''])
table('打开和交互（毫秒）',[('cold','首次打开',0),('warm','重开',0),('collapse','折叠绑定',1),('expand','展开绑定',1),('select','详情绑定',1)])
table('展开静置',[('idle_fps','FPS',1),('idle_p95','P95 ms',2),('idle_p99','P99 ms',2),('idle_over16','超过 16.67 ms 的帧占比 %',2),('idle_capture50','读取中位 ms',2),('idle_capture95','读取 P95 ms',2)])
table('滚动与悬停',[('down_fps','下滚 FPS',1),('down_p95','下滚 P95 ms',2),('up_fps','上滚 FPS',1),('up_p95','上滚 P95 ms',2),('hover_fps','悬停 FPS',1)])
table('流程图',[('nodes','节点',0),('edges','边',0),('graphCold','首次显示 ms',1),('graphWarm','重开 ms',1),('graph_fps','静置 FPS',1)])
lines.extend(['流程图在详情切换之后打开，P4 可以提前预热。首次显示指打开请求到首次绘制完成，含开发回放开销和等待，不能当成纯算法用时。合成组测试相同规模的图，变化的是背后的列表规模。未测试极密依赖图或多人网络。',''])
table('渲染与分配',[('elements','首布局元素',0),('layout','布局提交 ms',0),('idle_KiBframe','静置 KiB/帧',0),('idle_MiBsec','静置 MiB/s',1),('openMiB','首开单帧 MiB',1)])
table('世界与折叠对照（FPS）',[('world_fps','开书前',1),('collapsed_fps','全折叠',1),('closed_fps','关书后',1)])
lines.extend(['## 数据说明','','summary.csv 为按版本和规模汇总的中位数，runs.csv 为逐轮数据，stages.csv 为分阶段统计。tasks=0 表示项目样本。expanded 阶段若整段用于重建，没有稳定帧则留空。单次完整展开耗时另见 expand。原始 ZIP 含有效运行的逐帧表和截取的计时日志，另保留被排除的试跑记录。','', '源码内容 SHA-256（按排序拼接 src 文件内容，插桩前）','','- 旧版 `'+(root/'old/source.sha256').read_text()+'`','- P4 `'+(root/'new/source.sha256').read_text()+'`'])
(root/'P5.md').write_text('\n'.join(lines)+'\n',encoding='utf8')
with zipfile.ZipFile(root/'evidence.zip','w',zipfile.ZIP_DEFLATED) as z:
 for d in sorted(root.glob('*-*-*')):
  if not (d/'bench.csv').exists():continue
  sub=('excluded/' if d.name in ['500-1-old','500-1-new'] and (root/'500-4-new/bench.csv').exists() else 'samples/')+d.name
  z.write(d/'bench.csv',sub+'/bench.csv')
  z.writestr(sub+'/timings.txt','\n'.join(x for x in (d/'log.txt').read_text(errors='replace').splitlines() if re.search('^P5 |^BIND |first commit path=screens/quest_log|PortholeQuest Flowchart|Loaded .*quests,|Open source=bench|Starting background layout|Finished background layout',x)))
 for f in ['P5.md','summary.csv','runs.csv','stages.csv']:z.write(root/f,f)
 for f in ['benchmark-p5.py','summarize-p5.py']:z.write(Path(__file__).parent/f,f)
print('OK',len(runs))
