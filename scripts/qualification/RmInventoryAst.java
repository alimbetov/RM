import com.sun.source.tree.*;
import com.sun.source.util.*;
import javax.tools.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/** Advisory parse-only Java inventory. No symbol resolution or runtime admission. */
public class RmInventoryAst {
    static final Set<String> MAPPINGS=Set.of("RequestMapping","GetMapping","PostMapping","PutMapping","DeleteMapping","PatchMapping");
    static final Pattern TABLE=Pattern.compile("(?i)\\b(FROM|JOIN|INSERT\\s+INTO|UPDATE|DELETE\\s+FROM)\\s+((?:crm|public|reporting|iam_pii)\\.[a-z_][a-z0-9_]*)\\b");
    static String simple(String s){return s.substring(s.lastIndexOf('.')+1);}
    static String field(String s){return s.replace("\\","\\\\").replace("\t","\\t").replace("\r","\\r").replace("\n","\\n");}
    static void row(String... cells){System.out.println(String.join("\t",Arrays.stream(cells).map(RmInventoryAst::field).toList()));}
    public static void main(String[] args)throws Exception{
        if(args.length!=1)throw new IllegalArgumentException("Usage: java RmInventoryAst.java <Java source root>");
        Path root=Path.of(args[0]).toAbsolutePath().normalize();
        List<Path> paths;try(var s=Files.walk(root)){paths=s.filter(p->p.toString().endsWith(".java")).sorted().toList();}
        if(paths.isEmpty())throw new IllegalArgumentException("No Java sources");
        var compiler=ToolProvider.getSystemJavaCompiler();if(compiler==null)throw new IllegalStateException("JDK required");
        var diagnostics=new DiagnosticCollector<JavaFileObject>();
        try(var fm=compiler.getStandardFileManager(diagnostics,null,StandardCharsets.UTF_8)){
            JavacTask task=(JavacTask)compiler.getTask(null,fm,diagnostics,List.of("-proc:none"),null,fm.getJavaFileObjectsFromPaths(paths));
            var units=new ArrayList<CompilationUnitTree>();task.parse().forEach(units::add);
            if(diagnostics.getDiagnostics().stream().anyMatch(d->d.getKind()==Diagnostic.Kind.ERROR)){
                diagnostics.getDiagnostics().forEach(d->System.err.println(d));throw new IllegalStateException("Java parse failed; inventory not emitted");
            }
            var positions=Trees.instance(task).getSourcePositions();
            row("kind","path","line","owner","detail","evidence");
            for(var unit:units){
                String file=root.relativize(Path.of(unit.getSourceFile().toUri())).toString();
                String pkg=unit.getPackageName()==null?"":unit.getPackageName().toString();
                row("FILE",file,"1",pkg,"COMPILATION_UNIT","PARSED");
                new TreePathScanner<Void,Void>(){
                    final Deque<String> classes=new ArrayDeque<>(),methods=new ArrayDeque<>();
                    String owner(){return classes.isEmpty()?pkg:pkg+"."+String.join("$",classes);}
                    String method(){return methods.isEmpty()||!methods.peekLast().startsWith(owner()+"#")?owner():methods.peekLast();}
                    void emit(String kind,Tree node,String detail,String evidence){long pos=positions.getStartPosition(unit,node);row(kind,file,pos<0?"?":Long.toString(unit.getLineMap().getLineNumber(pos)),method(),detail,evidence);}
                    void annotations(ModifiersTree mods,boolean type){for(var a:mods.getAnnotations()){String n=simple(a.getAnnotationType().toString());if(MAPPINGS.contains(n))emit(type?"CLASS_MAPPING":"METHOD_MAPPING",a,n,a.toString());if(n.equals("Transactional"))emit("TRANSACTION_ANNOTATION",a,n,a.toString());if(type&&(n.equals("RestController")||n.equals("Controller")))emit("CONTROLLER",a,n,a.toString());}}
                    @Override public Void visitClass(ClassTree t,Void p){String name=t.getSimpleName().toString();if(name.isEmpty())name="<anonymous@"+positions.getStartPosition(unit,t)+">";classes.addLast(name);emit("TYPE",t,t.getKind().name(),name);annotations(t.getModifiers(),true);try{return super.visitClass(t,p);}finally{classes.removeLast();}}
                    @Override public Void visitMethod(MethodTree t,Void p){String signature=t.getName()+"("+String.join(",",t.getParameters().stream().map(x->x.getType().toString()).toList())+")";methods.addLast(owner()+"#"+signature);emit("METHOD",t,signature,"PARSED_DECLARATION");annotations(t.getModifiers(),false);try{return super.visitMethod(t,p);}finally{methods.removeLast();}}
                    @Override public Void visitNewClass(NewClassTree t,Void p){emit("CONSTRUCTOR_HINT",t,t.getIdentifier().toString(),"arity="+t.getArguments().size()+";UNRESOLVED");return super.visitNewClass(t,p);}
                    @Override public Void visitMethodInvocation(MethodInvocationTree t,Void p){emit("CALL_HINT",t,t.getMethodSelect().toString(),"arity="+t.getArguments().size()+";UNRESOLVED");return super.visitMethodInvocation(t,p);}
                    @Override public Void visitMemberReference(MemberReferenceTree t,Void p){emit("METHOD_REFERENCE_HINT",t,t.toString(),"UNRESOLVED");return super.visitMemberReference(t,p);}
                    @Override public Void visitLiteral(LiteralTree t,Void p){if(t.getValue() instanceof String value){var m=TABLE.matcher(value);while(m.find())emit("SQL_TABLE_HINT",t,m.group(2).toLowerCase(Locale.ROOT),m.group(1).toUpperCase(Locale.ROOT).replaceAll("\\s+"," "));}return super.visitLiteral(t,p);}
                }.scan(unit,null);
            }
        }
    }
}
