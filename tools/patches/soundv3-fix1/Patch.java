import java.nio.file.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

public final class Patch implements Opcodes {
    static final String B="dev/bustling/";
    static final String R=B+"CrowdRagdolls";
    static final String REQ=B+"LayoutPayloads$CrowdHitRequest";

    public static void main(String[] args)throws Exception {
        try (var in=new ZipFile(args[0])) {
            for(String key:new String[]{B+"ServerCrowdCompute",R}) {
                String path=key+".class";
                var reader=new ClassReader(in.getInputStream(in.getEntry(path)));
                var writer=new ClassWriter(reader,0);
                int[] edits={0};
                reader.accept(new ClassVisitor(ASM9,writer) {
                    public MethodVisitor visitMethod(int access,String name,String desc,String sig,String[] ex){
                        var original=super.visitMethod(access,name,desc,sig,ex);
                        if(key.equals(R)||!name.equals("handleClientHit"))return original;
                        if(!desc.endsWith("L"+REQ+";)V")||(access&ACC_STATIC)==0)throw new AssertionError(desc);
                        return new MethodNode(ASM9,access,name,desc,sig,ex){
                            public void visitEnd(){
                                for(var op:instructions.toArray()){
                                    if(!(op instanceof FieldInsnNode f) || f.getOpcode()!=GETFIELD || !f.name.equals("lastHitTick"))continue;
                                    var gate=f.getPrevious().getPrevious().getPrevious();
                                    if(!(gate instanceof JumpInsnNode skip) || gate.getOpcode()!=IFNE ||
                                       !(gate.getPrevious() instanceof MethodInsnNode test) || !test.owner.equals(REQ) ||
                                       !test.name.equals("explosive"))throw new AssertionError("cooldown shape");
                                    // Keep the local anim2 hitStamp patch. Reuse the existing explosive branch target.
                                    var check=new InsnList();
                                    check.add(new VarInsnNode(ALOAD,1));
                                    check.add(new MethodInsnNode(INVOKEVIRTUAL,REQ,"bloodKind","()B",false));
                                    check.add(new InsnNode(ICONST_1));
                                    check.add(new JumpInsnNode(IF_ICMPEQ,skip.label));
                                    instructions.insert(gate,check);
                                    edits[0]++;
                                }
                                accept(original);
                            }
                        };
                    }
                    public void visitEnd(){
                        if(key.equals(R)){
                            // The owning class can access private nested types without reflection or an access widener.
                            var m=super.visitMethod(ACC_STATIC,"collectActiveSkinTextures","(Ljava/util/Set;)V",null,null);
                            m.visitCode();
                            collect(m,"RAGDOLLS","Ragdoll");
                            collect(m,"SHARDS","SeveredPart");
                            m.visitInsn(RETURN);m.visitMaxs(2,3);m.visitEnd();edits[0]++;
                        }
                        super.visitEnd();
                    }
                },0);
                if(edits[0]!=1)throw new AssertionError(key+" expected one change");
                Path out=Path.of("patched",path);
                Files.createDirectories(out.getParent());
                Files.write(out,writer.toByteArray());
            }
        }
    }

    static void collect(MethodVisitor m,String field,String type){
        Label loop=new Label(),end=new Label();
        m.visitFieldInsn(GETSTATIC,R,field,"Ljava/util/List;");
        m.visitMethodInsn(INVOKEINTERFACE,"java/util/List","iterator","()Ljava/util/Iterator;",true);
        m.visitVarInsn(ASTORE,1);
        m.visitLabel(loop);
        m.visitFrame(F_FULL,2,new Object[]{"java/util/Set","java/util/Iterator"},0,null);
        m.visitVarInsn(ALOAD,1);
        m.visitMethodInsn(INVOKEINTERFACE,"java/util/Iterator","hasNext","()Z",true);
        m.visitJumpInsn(IFEQ,end);
        m.visitVarInsn(ALOAD,1);
        m.visitMethodInsn(INVOKEINTERFACE,"java/util/Iterator","next","()Ljava/lang/Object;",true);
        m.visitTypeInsn(CHECKCAST,R+"$"+type);
        m.visitFieldInsn(GETFIELD,R+"$"+type,"appearance","L"+R+"$Appearance;");
        m.visitVarInsn(ASTORE,2);
        m.visitVarInsn(ALOAD,2);m.visitJumpInsn(IFNULL,loop);
        m.visitVarInsn(ALOAD,0);m.visitVarInsn(ALOAD,2);
        m.visitMethodInsn(INVOKEVIRTUAL,R+"$Appearance","texture","()Lnet/minecraft/resources/ResourceLocation;",false);
        m.visitMethodInsn(INVOKEINTERFACE,"java/util/Set","add","(Ljava/lang/Object;)Z",true);
        m.visitInsn(POP);m.visitJumpInsn(GOTO,loop);
        m.visitLabel(end);m.visitFrame(F_SAME,0,null,0,null);
    }
}
