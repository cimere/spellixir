package trial;

import com.google.gson.GsonBuilder;
import com.intellij.ide.impl.OpenProjectTask;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.application.*;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.highlighter.*;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ex.ProjectManagerEx;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.psi.*;
import java.nio.file.*;
import java.util.*;

// Disposable #42 probe. Can both observers reject stale results?
public class Probe implements ApplicationStarter {
    final Map<String,Object> report = new LinkedHashMap<>();
    final List<Object> samples = new ArrayList<>();
    public boolean isHeadless() { return true; }
    static void require(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException(reason);
    }
    public void main(List<String> args) {
        var root = Path.of(args.get(1));
        var app = ApplicationManager.getApplication();
        report.put("samples", samples);
        try {
            report.put("build", ApplicationInfo.getInstance().getBuild().asString());
            report.put("java", System.getProperty("java.runtime.version"));
            report.put("heap", Runtime.getRuntime().maxMemory());
            var id = args.get(2);
            for (var name : List.of("org.elixir_lang","com.cimere.spellixir")) {
                var plugin = PluginManagerCore.getPlugin(PluginId.getId(name));
                require((plugin != null && plugin.isEnabled()) == name.equals(id), "unexpected plugin "+name);
                if (!name.equals(id)) continue;
                report.put("version", plugin.getVersion());
                if (name.equals("org.elixir_lang")) {
                    var c = plugin.getPluginClassLoader().loadClass("org.elixir_lang.settings.ElixirExperimentalSettings");
                    var state = c.getMethod("getState").invoke(app.getService(c));
                    var enabled = state.getClass().getMethod("getEnableMixDepsCheck").invoke(state);
                    require(Boolean.FALSE.equals(enabled), "automatic Mix checks enabled");
                    report.put("mixDepsCheck", enabled);
                }
            }
            var pm = ProjectManagerEx.getInstanceEx();
            var p = Objects.requireNonNull(pm.openProject(root, OpenProjectTask.build().asNewProject()));
            try {
                app.invokeAndWait(() -> edit(p, root, id.equals("plain")));
            } finally { app.invokeAndWait(() -> pm.forceCloseProject(p)); }
            report.put("passed", true);
        } catch (Throwable t) {
            t.printStackTrace();
            report.put("failure", t.toString());
        }
        try { Files.writeString(root.resolveSibling("result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report)); }
        catch (Exception e) { e.printStackTrace(); System.exit(2); }
        System.exit(report.containsKey("passed") ? 0 : 1);
    }

    static int scan(EditorHighlighter h, List<Object> tokens) {
        int end = 0, count = 0;
        for (var i = h.createIterator(0); !i.atEnd(); i.advance()) {
            if (i.getStart()!=end || i.getEnd()<end || ++count>1000)
                throw new IllegalStateException("bad coverage "+end+" -> "+i.getStart()+".."+i.getEnd());

            end = i.getEnd();
            if (tokens != null) tokens.add(Arrays.asList(end,i.getTokenType(),i.getTextAttributes().clone()));
        }
        return end;
    }
    static void walk(com.intellij.lang.ASTNode n, StringBuilder s) {
        s.append('(').append(n.getElementType()).append(':').append(n.getTextLength());
        for (var child=n.getFirstChildNode(); child!=null; child=child.getTreeNext()) walk(child,s);
        s.append(')');
    }
    void edit(Project p, Path root, boolean plain) {
        long start = System.nanoTime();
        var vf = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(root.resolve("sample.ex"));
        if (plain) ApplicationManager.getApplication().runWriteAction((Runnable) () ->
            com.intellij.openapi.fileTypes.FileTypeManager.getInstance().associateExtension(PlainTextFileType.INSTANCE,"ex"));
        var doc = FileDocumentManager.getInstance().getDocument(vf);
        var psi = PsiManager.getInstance(p).findFile(vf);
        var dm = PsiDocumentManager.getInstance(p);
        var ef = EditorFactory.getInstance();
        var ed = (EditorEx)ef.createEditor(doc,p,vf,false);
        try {
            report.put("setupNs", System.nanoTime()-start);
            report.put("type",vf.getFileType().getName());
            report.put("provider",vf.getFileType().getClass().getName());
            report.put("scheme",ed.getColorsScheme().getName());
            report.put("highlighter",ed.getHighlighter().getClass().getName());
            require(plain ? vf.getFileType()==PlainTextFileType.INSTANCE :
                vf.getFileType().getName().equalsIgnoreCase("Elixir"),"file type");
            String source = doc.getText();
            int pos = source.indexOf("hello")+5;
            for (String phase : List.of("warmup","sample","validate","negative")) {
                for (String metric : List.of("tokens","psi")) {
                    boolean negative = phase.equals("negative");
                    if (negative && metric.equals("tokens")) continue;
                    for (boolean insert : List.of(true,false)) {
                        long t = System.nanoTime();
                        WriteCommandAction.runWriteCommandAction(p, (Runnable) () -> {
                            if (insert) doc.insertString(pos,"!"); else doc.deleteString(pos,pos+1);
                        });
                        long mutation = System.nanoTime()-t;
                        if (metric.equals("tokens")) {
                            require(scan(ed.getHighlighter(),null)==doc.getTextLength(),"incomplete scan");
                        } else {
                            if (!negative) dm.commitDocument(doc);
                            boolean committed = dm.isCommitted(doc) && dm.getLastCommittedStamp(doc)==doc.getModificationStamp();
                            if (negative) {
                                require(!committed,"negative control escaped");
                                report.put("negative", Map.of("valid",false,"reason","uncommitted revision",
                                    "document",doc.getModificationStamp(),"committed",dm.getLastCommittedStamp(doc)));
                                dm.commitDocument(doc);
                                WriteCommandAction.runWriteCommandAction(p,(Runnable) () -> doc.deleteString(pos,pos+1));
                                dm.commitDocument(doc);
                                require(doc.getText().equals(source),"negative control did not restore source");
                                break;
                            }
                            require(committed,"stale revision");
                            require(psi.getNode().getFirstChildNode()!=null,"missing root child");
                        }
                        long elapsed = System.nanoTime()-t;
                        if (!phase.equals("validate"))
                            samples.add(Map.of("phase",phase,"metric",metric,"insert",insert,"mutationNs",mutation,"totalNs",elapsed));
                        dm.commitDocument(doc);
                        require(doc.getText().equals(insert ? source.substring(0,pos)+"!"+source.substring(pos) : source),"wrong edit");
                        if (!phase.equals("validate")) continue;
                        var fresh = EditorHighlighterFactory.getInstance().createEditorHighlighter(vf,ed.getColorsScheme(),p);
                        fresh.setText(doc.getText());
                        var a = new ArrayList<Object>();
                        var b = new ArrayList<Object>();
                        require(scan(ed.getHighlighter(),a)==doc.getTextLength() && scan(fresh,b)==doc.getTextLength() && a.equals(b),"stale tokens");
                        var comment = fresh.createIterator(0).getTextAttributes();
                        var code = fresh.createIterator(source.indexOf("defmodule")).getTextAttributes();
                        require(comment.equals(code)==plain,"unexpected styling");
                        if (insert && metric.equals("tokens")) {
                            var markers = new ArrayList<String>();
                            for (var k=fresh.createIterator(0); !k.atEnd(); k.advance())
                                if (k.getStart()==k.getEnd()) markers.add(k.getStart()+" "+k.getTokenType());
                            report.put("markers", markers);
                            report.put("comment",comment.toString());
                            report.put("code",code.toString());
                        }
                        var copy = PsiFileFactory.getInstance(p).createFileFromText(vf.getName(),vf.getFileType(),doc.getText());
                        var x = new StringBuilder();
                        var y = new StringBuilder();
                        walk(psi.getNode(),x); walk(copy.getNode(),y);
                        require(psi.getText().equals(doc.getText()) && x.toString().equals(y.toString()),"stale PSI");
                    }
                }
            }
        } finally { ef.releaseEditor(ed); }
    }
}
