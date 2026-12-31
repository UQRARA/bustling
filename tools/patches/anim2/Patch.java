import java.nio.file.*;
import java.util.zip.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
public class Patch implements Opcodes {
 static String b="dev/bustling/";
 static int stamps,gate,disabled,queries,frames;
 public static void main(String[] args)throws Exception{
  try(var z=new ZipFile(args[0])){
   for(String c:List.of("ServerCrowdCompute$ServerActor","ServerCrowdCompute","WorldSystem","CrowdRagdolls")){
    String path=b+c+".class";
    var r=new ClassReader(z.getInputStream(z.getEntry(path)));
    var node=new ClassNode();r.accept(node,0);
    for(var m:node.methods){
     var il=m.instructions;
     for(var ins:il.toArray()){
      if(c.equals("ServerCrowdCompute$ServerActor")&&m.name.equals("<init>")&&ins instanceof FieldInsnNode f&&f.getOpcode()==PUTFIELD&&
        List.of("lastHitTick","lastStrikeTick","lastGunFxTick").contains(f.name)&&ins.getPrevious() instanceof LdcInsnNode l&&Long.valueOf(Long.MIN_VALUE).equals(l.cst)){
         l.cst=-1000L;stamps++;
      }
      if(m.name.equals("serverVanillaRangedKind")&&ins instanceof MethodInsnNode f&&f.name.equals("isRangedWeaponItem")){
       f.owner=b+"CompatState";f.name="arrow";gate++;
      }
      if(c.equals("WorldSystem")&&ins instanceof FieldInsnNode f&&f.name.equals("DISABLED_COMPAT")&&f.getOpcode()==PUTSTATIC){
       il.insertBefore(ins,new InsnNode(POP));
       il.insertBefore(ins,new FieldInsnNode(GETSTATIC,b+"CompatState","disabled","Ljava/util/Set;"));disabled++;
      }
      if(!c.equals("CrowdRagdolls"))continue;
      if(ins instanceof MethodInsnNode f&&f.owner.equals(b+"ClientSkinPacks")&&f.name.equals("selectSkin")&&f.getNext() instanceof JumpInsnNode j&&j.getOpcode()==IFNONNULL){
       f.name="hasResolvedPackSkin";f.desc=f.desc.substring(0,f.desc.indexOf(')')+1)+"Z";j.setOpcode(IFNE);queries++;
      }
      if(m.name.equals("applyImpactLocal")&&ins instanceof FieldInsnNode f&&f.name.equals("LAST_HIT_TICK")&&ins.getNext().getNext() instanceof MethodInsnNode get&&get.name.equals("get")){
       il.insertBefore(get,new VarInsnNode(ALOAD,10));
       il.set(get,new MethodInsnNode(INVOKESTATIC,b+"OpenWeaponCombatClient","hitStamp","(Ljava/util/Map;Ljava/lang/Object;Ldev/bustling/CrowdRagdolls$BloodKind;)Ljava/lang/Object;",false));frames++;
      }
     }
    }
    var w=new ClassWriter(r,ClassWriter.COMPUTE_MAXS);node.accept(w);
    Path file=Path.of("patched",path);Files.createDirectories(file.getParent());Files.write(file,w.toByteArray());
   }
   SideSplit.apply(z);
   if(stamps!=3||gate!=1||disabled!=1||queries!=3||frames!=1)throw new AssertionError(List.of(stamps,gate,disabled,queries,frames));
  }
 }
}
