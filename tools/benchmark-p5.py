"""Paired P5 runs. Needs Java 21 and the existing EditorTest fixture."""
import sys,subprocess,tempfile,shutil,hashlib,json,zipfile,io,time
from pathlib import Path
root=Path(__file__).resolve().parents[1]
fixture=Path(sys.argv[1]).resolve()
out=Path(tempfile.mkdtemp(prefix='p5-',dir=root/'build'))
print(out,flush=True)
base=out/'old'
new=out/'new'
archive=subprocess.check_output(['git','archive','--format=zip','51e4c41','src','build.gradle','settings.gradle','gradle.properties'],cwd=root)
zipfile.ZipFile(io.BytesIO(archive)).extractall(base)
new.mkdir()
for name in ['settings.gradle','gradle.properties','build.gradle']:
 shutil.copy(root/name,new)
shutil.copytree(root/'src',new/'src')
driver=r'''
 public static long captureTime;
 static long start,last,nextAction;
 static int stage,actions;
 static long[] times={8000,5000,34000,4500,4500,6500,6500,4000,8000,4500,1000,4000,2000,6000,5000};
 static StringBuilder csv=new StringBuilder("stage,ms,frame,capture,rows,scroll,range,allocated,action\n");
 static final com.sun.management.ThreadMXBean alloc=(com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
 static long bytes;
 static int action;
 public static void bench(net.neoforged.neoforge.client.event.RenderFrameEvent.Post event){
 var m=Minecraft.getInstance();
 if(m.player==null||m.getOverlay()!=null)return;
 long now=System.nanoTime();
 if(start==0){start=last=now;}
 var s=m.screen instanceof PortholeQuestScreen j?j:null;
 var list=s==null?null:s.getLinkedDocument().querySelector("#list-entries");
 double range=list==null?0:list.scrollHeight-list.getClientHeight();
 long elapsed=(now-start)/1000000;
 long used=alloc.getCurrentThreadAllocatedBytes();
 csv.append(stage+","+elapsed+","+((now-last)/1e6)+","+captureTime/1e6+","+(s==null?-1:s.hoverTargets.size())+","+(list==null?0:list.getScrollTop())+","+range+","+(used-bytes)+","+action+"\n");
 last=now;bytes=used;captureTime=0;action=0;
 if(s!=null && (stage==5||stage==6)){
 double f=Math.min(1,elapsed/5000d);
 list.setScrollTop(range*(stage==5?f:1-f));
 }
 if(stage==8 && s!=null && actions<10 && elapsed>=nextAction && !s.detailDirty && !s.listDirty){
 var entries=s.snapshot.groups().stream().flatMap(g->g.chapters().stream()).flatMap(c->c.entries().stream())
 .filter(e->s.snapshot.questHeaders().get(e.questId()).detailsAvailable()).limit(10).toList();
 s.openQuest(entries.get(actions%entries.size()));
 action=++actions;nextAction=elapsed+450;
 }
 if(elapsed<times[stage] || stage==8 && (actions<10 || s.detailDirty || elapsed<nextAction+1200))return;
 start=now;stage++;
 System.out.println("P5 "+stage+" "+m.screen+" actions="+actions);
 if(stage==2||stage==13)ink.myumoon.portholequest.client.sync.QuestLogController.benchOpen();
 if(stage==3||stage==4){
 for(var g:s.snapshot.groups())for(var c:g.chapters())s.expanded.put(c.id(),stage==4);
 s.listDirty=true;
 }
 if(stage==9||stage==11)s.openFlowchart();
 if(stage==10||stage==12){
 if(s.flowchartDialog==null)throw new AssertionError("graph not ready");
 s.closeFlowchart();
 }
 if(stage==12||stage==14)s.onClose();
 if(stage==15){
 try{java.nio.file.Files.writeString(java.nio.file.Path.of("bench.csv"),csv);}catch(Exception ex){throw new RuntimeException(ex);}
 m.stop();
 }
 }
 private void toggleChapter('''
def edit(p,a,b):
 s=p.read_text(encoding='utf8')
 assert a in s,a
 p.write_text(s.replace(a,b,1),encoding='utf8')
for d in (base,new):
 digest=hashlib.sha256()
 for f in sorted((d/'src').rglob('*')):
  if f.is_file():digest.update(f.read_bytes())
 (d/'source.sha256').write_text(digest.hexdigest())
 edit(d/'build.gradle','client()',"""client()
            programArguments.addAll '--quickPlaySingleplayer', 'EditorTest','--width','1280','--height','720'
            jvmArguments.addAll '-Xms2G','-Xmx5G'""")
 r=d/'src/main/java/ink/myumoon/portholequest'
 edit(r/'PortholeQuestClient.java','var controller =','NeoForge.EVENT_BUS.addListener(PortholeQuestScreen::bench); var controller =')
 edit(r/'client/sync/QuestLogController.java','private void open(', 'public static void benchOpen(){activeController.open("bench");} private void open(')
 edit(r/'client/sync/QuestLogRefreshCoordinator.java','QuestLogReadResult result = bridge.capture();','long t=System.nanoTime(); QuestLogReadResult result = bridge.capture(); PortholeQuestScreen.captureTime=System.nanoTime()-t;')
 p=r/'client/screen/PortholeQuestScreen.java'
 edit(p,'private void toggleChapter(',driver)
 edit(p,'refreshGuard.beginFrame(', 'mouseX=0;mouseY=0; if(stage==7){mouseX=frameLeft+60;mouseY=frameTop+100;} refreshGuard.beginFrame(')
 edit(p,'private void bindCurrentDocument() {','private void bindCurrentDocument() { long bindStart=System.nanoTime();')
 edit(p,'detailContentForLog.getChildElementCount());','detailContentForLog.getChildElementCount()); System.out.println("BIND "+stage+" "+(System.nanoTime()-bindStart)/1e6);')
def prepare(d,n):
 run=d/'run'
 shutil.copytree(fixture/'.chapter-detail-qa-2026-12-04/saves/EditorTest',run/'saves/EditorTest')
 q=run/'config/ftbquests/quests'
 if n==0: shutil.copytree(fixture/'config/ftbquests/quests',q)
 else:
  for z in ['chapters','lang']:(q/z).mkdir(parents=True)
  for f in ['data.snbt','chapter_groups.snbt']:shutil.copy(fixture/'.chapter-detail-qa-2026-12-04/config/ftbquests/quests'/f,q)
  lang=['{']
  for c in range(n//100):
   cid=f'71100000000000{c:02}'
   lang.append(f'chapter.{cid}.title: "Chapter {c}"')
   s=['{',f'id: "{cid}"',f'filename: "test{c}"',f'order_index: {c}','group: ""','quests: [']
   for i in range(100):
    k=f'0000000000{c:02}{i:02}'
    deps=[i-1] if i else []
    if i>5 and i%10==0:deps.append(i-5)
    edge=' dependencies: '+json.dumps([f'410000000000{c:02}{v:02}' for v in deps]) if deps else ''
    s.append('{ id: "41'+k+'"'+edge+' tasks: [{ id: "51'+k+'" type: "checkmark" }] rewards: [{ id: "61'+k+'" type: "xp" xp: 5 }] x: '+str(i)+'.0d y: 0.0d }')
    lang.extend([f'quest.41{k}.title: "Test quest {c}-{i}"',f'quest.41{k}.description: ["Collect some resources and finish this task."]'])
   (q/f'chapters/test{c}.snbt').write_text('\n'.join(s+[']','}']))
  (q/'lang/en_us.snbt').write_text('\n'.join(lang+['}']))
 (run/'options.txt').write_text('version:3955\nenableVsync:false\nmaxFps:260\nrenderDistance:4\nsimulationDistance:5\npauseOnLostFocus:false\nguiScale:2\nonboardAccessibility:false\n')
 (run/'config/portholequest-client.toml').write_text('[journal]\ndefaultListFilter = "ALL"\ndefaultChapterExpanded = true\n')
for cycle in range(3):
 for ix,n in enumerate([500,2000,100,1000,0]):
  for d in ((base,new) if (cycle+ix)%2==0 else (new,base)):
   dest=out/f'{n}-{cycle+1}-{d.name}'
   print('START',dest.name,time.strftime('%H:%M:%S'),flush=True)
   prepare(d,n)
   with open(d/'log.txt','w',encoding='utf8') as log:
    status=subprocess.run([str(root/'gradlew.bat'),'-p',str(d),'--offline','runClient'],cwd=root,stdout=log,stderr=subprocess.STDOUT).returncode
   (d/'run').rename(dest)
   (d/'log.txt').rename(dest/'log.txt')
   print('END',dest.name,status,(dest/'bench.csv').exists(),flush=True)
   if status and not (out/'500-1-old/bench.csv').exists():sys.exit(1)
