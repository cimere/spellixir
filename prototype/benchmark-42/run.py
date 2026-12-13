"""Disposable feasibility probe for #42. Run from repository root on Apple Silicon."""
import hashlib, json, os, platform, subprocess, tempfile, zipfile
from pathlib import Path

here = Path(__file__).resolve().parent
cache = Path.home()/'.gradle/caches'
ide = next(cache.glob('*/transforms/*/transformed/idea-2026.1.4-aarch64'))
jbr = ide/'jbr/Contents/Home/bin'
launch = json.loads((ide/'Resources/product-info.json').read_text())['launch'][0]
work = Path('build/probe42').resolve()
work.mkdir(parents=True,exist_ok=True)
run = Path(tempfile.mkdtemp(dir=work))
print(run,flush=True)
def sha(path):
    with path.open('rb') as f:
        h = hashlib.sha256()
        for block in iter(lambda:f.read(1024*1024),b''):
            h.update(block)
        return h.hexdigest()
elixir = work/'elixir.zip'
if not elixir.exists():
    subprocess.run(['curl','-fsSL','https://plugins.jetbrains.com/files/7522/1131817/intellij-elixir-24.0.1.zip','-o',elixir],check=True)
if sha(elixir) != '4d5800bb863e30aa6b73e42ea5f8ec634e705229aad7231f4ce918e063e357f0':
    raise ValueError('unexpected Marketplace ZIP')
spell = Path('build/distributions/spellixir-0.1.7.zip')
classes = run/'classes'
subprocess.run([jbr/'javac','-proc:none','-cp',f'{ide}/lib/*:{ide}/lib/modules/*','-d',classes,here/'Probe.java'],check=True)
probe = run/'probe.jar'
with zipfile.ZipFile(probe,'w') as z:
    z.write(classes/'trial/Probe.class','trial/Probe.class')
    z.writestr('META-INF/plugin.xml','''<idea-plugin><id>trial.probe</id><name>Disposable comparison</name>
    <version>1</version><vendor>cimere</vendor><depends>com.intellij.modules.platform</depends>
    <extensions defaultExtensionNs="com.intellij"><appStarter id="trial42" implementation="trial.Probe"/></extensions></idea-plugin>''')
env = dict(os.environ,PATH='/usr/bin:/bin')
summary = dict(os=platform.platform(),cpu=subprocess.check_output(['sysctl','-n','machdep.cpu.brand_string'],text=True).strip(),
               hostSha256=sha(next(cache.glob('modules-2/files-2.1/idea/idea/2026.1.4/*/*.dmg'))),
               probeSource=sha(here/'Probe.java'),runner=sha(Path(__file__)),trials=[])
for name,archive in [('com.cimere.spellixir',spell),('plain',None),('org.elixir_lang',elixir)]:
    root = run/name
    for folder in ['config/options','system','plugins/probe/lib','project','log']:
        (root/folder).mkdir(parents=True)
    (root/'plugins/probe/lib/probe.jar').write_bytes(probe.read_bytes())
    if archive:
        with zipfile.ZipFile(archive) as z: z.extractall(root/'plugins')
    (root/'config/options/elixir.experimental.xml').write_text('<application><component name="org.elixir_lang.settings.ElixirExperimentalSettings"><option name="enableMixDepsCheck" value="false"/></component></application>')
    fixture = root/'project/sample.ex'
    fixture.write_text('# canary\ndefmodule Demo do\n  def greet(name), do: "hello #{name}"\nend\n')
    ids = 'trial.probe'+(','+name if archive else '')
    cmd = [str(jbr/'java'),*[s.replace('$APP_PACKAGE/Contents',str(ide)) for s in launch['additionalJvmArguments']],
           '-Xmx2g','-Djava.awt.headless=true','-Didea.initially.ask.config=false','-Didea.trust.all.projects=true',
           '-Didea.home.path='+str(ide),'-Didea.load.plugins.id='+ids,
           *[f'-Didea.{d}.path={root}/{d}' for d in ['plugins','system','config','log']],
           '-cp',':'.join(str(ide/'lib'/jar) for jar in launch['bootClassPathJarNames']),
           launch['mainClass'],'trial42',str(root/'project'),name]
    record = dict(id=name,archive=sha(archive) if archive else None,fixture=sha(fixture),command=cmd)
    with (root/'console.log').open('w') as log:
        try:
            record['exit'] = subprocess.run(cmd,stdout=log,stderr=subprocess.STDOUT,env=env,timeout=60).returncode
        except subprocess.TimeoutExpired:
            record['exit'] = 'timeout'
    if (root/'result.json').exists():
        record.update(json.loads((root/'result.json').read_text()))
    log = (root/'console.log').read_text(errors='replace')
    record['pluginError'] = 'Plugin to blame:' in log
    record['valid'] = (record['exit']==0 and record.get('passed') is True
                       and len(record['samples'])==8 and not record['pluginError']
                       and record.get('negative',{}).get('valid') is False)
    print(name,record['valid'],record.get('failure'),flush=True)
    summary['trials'].append(record)
    (run/'evidence.json').write_text(json.dumps(summary,indent=2))
if not all(t['valid'] for t in summary['trials']): raise SystemExit(1)
