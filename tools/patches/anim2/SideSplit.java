import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.file.*;

/** Separate the client methods in legacy mixed classes from dedicated-server classes.
 * Keep the client methods byte-for-byte equivalent at instruction level. */
final class SideSplit implements Opcodes {
 static final String root="dev/bustling/";
 static final Set<String> client=Set.of("sendRagdollCombatMode","canSendHit","canSendStrike","canSendGunFx","updateInfluence");
 static void save(ClassNode n)throws IOException{
  var out=new ClassWriter(0);
  n.accept(out);
  var p=Path.of("patched",n.name+".class");Files.createDirectories(p.getParent());Files.write(p,out.toByteArray());
 }
 static ClassNode read(ZipFile z,String name)throws IOException{
  String key=root+name+".class";
  var f=Path.of("patched",key);
  var data=Files.isRegularFile(f)?Files.readAllBytes(f):z.getInputStream(z.getEntry(key)).readAllBytes();
  var n=new ClassNode();new ClassReader(data).accept(n,0);return n;
 }
 static ClassNode companion(ClassNode original,String name){
  var n=new ClassNode();n.visit(original.version,ACC_FINAL|ACC_SUPER|ACC_SYNTHETIC,name,null,"java/lang/Object",null);
  n.nestHostClass=original.name;
  if(original.nestMembers==null)original.nestMembers=new ArrayList<>();
  original.nestMembers.add(n.name);return n;
 }
 static MethodNode forward(MethodNode original,String owner){
  var m=new MethodNode(original.access,original.name,original.desc,original.signature,null);
  int i=0;
  for(Type t:Type.getArgumentTypes(original.desc)){
   m.visitVarInsn(t.getOpcode(ILOAD),i);i+=t.getSize();
  }
  m.visitMethodInsn(INVOKESTATIC,owner,m.name,m.desc,false);
  var ret=Type.getReturnType(m.desc);
  m.visitInsn(ret.getOpcode(IRETURN));m.visitMaxs(Math.max(i,ret.getSize()),i);
  return m;
 }
 static void split(ZipFile z,String name)throws IOException{
  ClassNode n=read(z,name),side=companion(n,n.name+"$ClientOps");
  for(var m:new ArrayList<>(n.methods)){
   boolean move=switch(name){
    case "LayoutPayloads"->client.contains(m.name);
    case "AppearanceModes"->Set.of("preview","reset","set","blockPick").contains(m.name);
    case "Texts"->m.name.equals("tr")&&m.desc.contains("[Ljava/lang/Object;");
    default->false;
   };
   if(!move)continue;
   if(!n.methods.remove(m))throw new AssertionError(name);
   if(!m.desc.contains("net/minecraft/client/"))n.methods.add(forward(m,side.name));
   side.methods.add(m);
  }
  if(side.methods.size()!=(name.equals("LayoutPayloads")?5:name.equals("AppearanceModes")?4:1))throw new AssertionError(name);
  save(side);save(n);
 }
 static void apply(ZipFile z)throws IOException{
  for(String name:List.of("LayoutPayloads","AppearanceModes","Texts"))split(z,name);
  ClassNode poly=read(z,"PolygonTool"),geometry=new ClassNode();
  geometry.visit(poly.version,ACC_FINAL|ACC_SUPER,root+"CommonPolygonGeometry",null,"java/lang/Object",null);
  for(var m:poly.methods)if(Set.of("cross","triangle","triangulate").contains(m.name)){
   for(var i:m.instructions)if(i instanceof MethodInsnNode call&&call.owner.equals(poly.name))call.owner=geometry.name;
   geometry.methods.add(m);
  }
  if(geometry.methods.size()!=3)throw new AssertionError("triangulation");
  save(geometry);
  int updated=0;
  for(var name:List.of("CrowdFlow","CrowdRagdolls","CrowdNavigation")){
   var n=read(z,name);
   int delta=0;
   for(var m:n.methods)for(var ins:m.instructions)if(ins instanceof MethodInsnNode call){
    if(call.owner.equals(poly.name)&&call.name.equals("triangulate")){call.owner=geometry.name;delta++;}
    if(call.owner.equals(root+"LayoutPayloads")&&client.contains(call.name)&&call.desc.contains("net/minecraft/client/")){
     call.owner+="$ClientOps";delta++;
    }
   }
   if(delta==0)throw new AssertionError(name);
   save(n);updated+=delta;
  }
  if(updated<5)throw new AssertionError("calls "+updated);
 }
}
