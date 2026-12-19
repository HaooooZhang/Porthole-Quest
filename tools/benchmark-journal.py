"""Run from the repository with Python 3 and Java 21. Only the isolated copy is instrumented."""
import argparse
import os
import subprocess
import tempfile
from pathlib import Path
import shutil
parser = argparse.ArgumentParser()
parser.add_argument("fixture", type=Path, help="Test run directory with saves/EditorTest and config/ftbquests/quests")
parser.add_argument("--tasks", type=int, choices=[100, 500, 1000, 2000], default=500)
parser.add_argument("--graph", action="store_true", help="Check history and open a graph after scrolling with --select")
parser.add_argument("--select", action="store_true", help="Select visible quests during stage 4")
parser.add_argument("--chain", action="store_true", help="Connect the 100 tasks in each chapter")
parser.add_argument("--timing", choices=["CHAPTER", "WORLD", "JOURNAL", "ON_DEMAND"])
args = parser.parse_args()
fixture = args.fixture.resolve(strict=True)
root = Path(__file__).resolve().parents[1]
(root / "build").mkdir(exist_ok=True)
project = Path(tempfile.mkdtemp(dir=root / "build", prefix="journal-"))
print(project, flush=True)
for name in ["settings.gradle", "gradle.properties", "build.gradle"]:
    shutil.copy(root / name, project)
shutil.copytree(root / "src", project / "src")
shutil.copytree(fixture / "saves/EditorTest", project / "run/saves/EditorTest")
os.chdir(project)
q=Path('run/config/ftbquests/quests')
for d in ['chapters','lang']: (q/d).mkdir(parents=True,exist_ok=True)
for f in ['data.snbt','chapter_groups.snbt']: shutil.copy(fixture/'config/ftbquests/quests'/f,q)
if args.timing:
    Path("run/config/portholequest-client.toml").write_text(
        f'[journal]\nflowchartComputeTiming = "{args.timing}"\n', encoding="utf8")
lang=['{']
for c in range(args.tasks // 100):
 cid=f'71100000000000{c:02}'
 lang.append(f'chapter.{cid}.title: "Chapter {c}"')
 s=['{',f'id: "{cid}"',f'filename: "test{c}"',f'order_index: {c}','group: ""','quests: [']
 for i in range(100):
  k=f'0000000000{c:02}{i:02}'
  s.append('{ id: "41'+k+'" tasks: [{ id: "51'+k+'" type: "checkmark" }] rewards: [{ id: "61'+k+'" type: "xp" xp: 5 }] x: '+str(i)+'.0d y: 0.0d }')
  if args.chain and i:
   parent = f'410000000000{c:02}{i-1:02}'
   s[-1] = s[-1].replace(' tasks:', f' dependencies: ["{parent}"] tasks:')
  lang.extend([f'quest.41{k}.title: "Test quest {c}-{i}"',f'quest.41{k}.description: ["Collect some resources and finish this task."]'])
 (q/f'chapters/test{c}.snbt').write_text('\n'.join(s+[']','}']))
(q/'lang/en_us.snbt').write_text('\n'.join(lang+['}']))
Path('run/options.txt').write_text('version:3955\nenableVsync:false\nmaxFps:260\nrenderDistance:4\nsimulationDistance:5\npauseOnLostFocus:false\nguiScale:2\nonboardAccessibility:false\n')
def edit(p,a,b):
 t=p.read_text(encoding='utf8')
 assert a in t,a
 p.write_text(t.replace(a,b,1),encoding='utf8')
edit(Path('build.gradle'),'client()',"""client()
            programArguments.addAll '--quickPlaySingleplayer', 'EditorTest','--width','1280','--height','720'""")
r=Path('src/main/java/ink/myumoon/portholequest')
edit(r/'PortholeQuestClient.java','var controller =','NeoForge.EVENT_BUS.addListener(PortholeQuestScreen::bench); var controller =')
edit(r/'client/sync/QuestLogController.java','private void open(', 'public static void benchOpen(){activeController.open("bench");} private void open(')
edit(r/'client/sync/QuestLogRefreshCoordinator.java','QuestLogReadResult result = bridge.capture();','long t=System.nanoTime(); QuestLogReadResult result = bridge.capture(); PortholeQuestScreen.captureTime=System.nanoTime()-t;')
p=r/'client/screen/PortholeQuestScreen.java'
edit(p,'refreshGuard.beginFrame(', 'mouseX=0;mouseY=0; if(stage==5){mouseX=frameLeft+100;mouseY=frameTop+100;} refreshGuard.beginFrame(')
edit(p,'private void toggleChapter(','''
 public static long captureTime;
 static long start,last,lastReport;
 static int stage;
 static StringBuilder csv=new StringBuilder("stage,ms,frame,capture,rows\\n");
 public static void bench(net.neoforged.neoforge.client.event.RenderFrameEvent.Post e){
 var m=Minecraft.getInstance();
 if(m.player==null||m.getOverlay()!=null)return;
 long n=System.nanoTime();
 if(start==0){start=last=n;}
 var s=m.screen instanceof PortholeQuestScreen j?j:null;
 csv.append(stage+","+((n-start)/1000000)+","+((n-last)/1e6)+","+(captureTime/1e6)+","+(s==null?-1:s.hoverTargets.size())+"\\n");
 captureTime=0;last=n;
 if(s!=null && stage>=5 && stage<=6){
 var el=s.getLinkedDocument().querySelector("#list-entries");
 double range=el.scrollHeight-el.getClientHeight();
 double f=Math.min(1,(n-start)/4e9);
 el.setScrollTop(range*(stage==5?f:1-f));
 if(n-lastReport>500000000L){lastReport=n; System.out.println("PROBE "+stage+" "+range+" "+el.getScrollTop()+" "+(s.hoverTargets.isEmpty()?0:s.hoverTargets.getFirst().fullTitle())+" "+(s.hoverTargets.isEmpty()?0:s.hoverTargets.getLast().fullTitle()));}
 }
 if(n-start<(stage==0?8000L:6000L)*1000000)return;
 start=n;stage++;
 System.out.println("BENCH "+stage+" "+m.screen);
 if(stage==2)ink.myumoon.portholequest.client.sync.QuestLogController.benchOpen();
 if(stage>=3&&stage<=6&&s!=null&&stage!=5){
 for(var g:s.snapshot.groups())for(var c:g.chapters())s.expanded.put(c.id(),stage!=3);
 s.listDirty=true;
 }
 if(stage==7&&s!=null)s.onClose();
 try{java.nio.file.Files.writeString(java.nio.file.Path.of("bench.csv"),csv);}catch(Exception ex){throw new RuntimeException(ex);}
 if(stage==8)m.stop();
 }
 private void toggleChapter(''')


if args.select:
    edit(p, 'private void bindCurrentDocument() {', '''private void bindCurrentDocument() {
        long bindStart = System.nanoTime();
        var oldWindow = listWindow;''')
    edit(p, 'detailContentForLog.getChildElementCount());', '''detailContentForLog.getChildElementCount());
        if (stage == 4) System.out.println("SELECT " + detail.kind() + " " + detail.questId()
                + " " + (oldWindow == listWindow) + " " + (System.nanoTime()-bindStart)/1e6);''')
    edit(p, 'if(s!=null && stage>=5', '''if (stage == 4 && s != null && n-start > 500000000L && n-lastReport > 300000000L) {
     lastReport=n;
     var entries=s.snapshot.groups().getFirst().chapters().getFirst().entries();
     s.openQuest(entries.get((int)((n-start)/300000000L)%8));
 }
 if(s!=null && stage>=5''')

if args.graph:
    if not args.select:
        parser.error("--graph needs --select")
    edit(p, 'if(stage==7&&s!=null)s.onClose();', '''if(stage==7 && s!=null){
        if(s.snapshot.questDetails().size()!=1 || !s.snapshot.graphQuests().isEmpty()) throw new AssertionError("page scope");
        long previous=s.detail.questId();
        s.returnFromHistory();
        if(s.detail.questId()==previous || !s.snapshot.questDetails().containsKey(s.detail.questId())) throw new AssertionError("history");
        s.openFlowchart();
        if(s.preparingGraph()){
            var first=s.layoutRequest;
            s.closeFlowchart();
            if(s.preparingGraph() || s.flowchartDialog!=null) throw new AssertionError("cancel");
            s.openFlowchart();
            if(first!=s.layoutRequest) throw new AssertionError("duplicate calculation");
            System.out.println("PAGE_CHECK cancelled and reused");
        }
    }
    if(stage==8 && s!=null){
        if(s.flowchartDialog==null || s.flowchartDialog.graph().nodes().size()!=100) throw new AssertionError("graph scope");
        var geometry=s.layoutRequest.result().getNow(null);
        s.closeFlowchart();
        s.openFlowchart();
        if(s.flowchartDialog==null || s.layoutRequest.result().getNow(null)!=geometry) throw new AssertionError("cache miss");
        System.out.println("PAGE_CHECK history and graph passed");
    }
    if(stage==8 && s!=null){s.closeFlowchart(); s.onClose();}''')
    edit(p, 'if(stage==8)m.stop();', 'if(stage==9)m.stop();')

wrapper = root / ("gradlew.bat" if os.name == "nt" else "gradlew")
with open("out.txt", "w", encoding="utf8") as log:
    subprocess.run([str(wrapper), "-p", str(project), "--offline", "runClient"],
                   stdout=log, stderr=subprocess.STDOUT, check=True)
log_text = Path("out.txt").read_text(errors="replace")
if args.graph and args.chain and "nodes=100 edges=99" not in log_text:
    raise RuntimeError("Unexpected dependency count in test graph")
if args.graph and "PAGE_CHECK history and graph passed" not in log_text: raise RuntimeError("Graph test failed")
if ("BENCH 9 null" if args.graph else "BENCH 8 null") not in log_text or f"entries={args.tasks} " not in log_text:
    raise RuntimeError("Unexpected scenario. Check out.txt before interpreting results.")
print("Stages: 0 warmup, 1 world, 2 open, 3 collapsed, 4 expanded, 5 down, 6 up, 7 closed")
if args.graph: print("Graph run overrides stages 7 graph, 8 closed")
print(project / "run/bench.csv")
