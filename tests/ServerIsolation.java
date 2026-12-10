import java.util.*;
import java.util.jar.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Walk application bytecode, including lambda implementation handles and static initializers. */
public class ServerIsolation {
    record Ref(String owner, String name, String desc) {}
    static final Map<String, ClassNode> classes = new HashMap<>();
    static final Map<Ref, Ref> parent = new HashMap<>();
    static final Queue<Ref> work = new ArrayDeque<>();
    static final String ROOT = "dev/bustling/";
    static void check(Ref from, String member) {
        if (member.contains("net/minecraft/client/") || member.contains(ROOT + "PolygonTool")
                || member.contains(ROOT + "CrowdFlow") || member.matches(".*dev/bustling/PathBranches[.](create|attach|moved)\\(.*")) {
            var path = new ArrayList<String>();
            for (Ref p = from; p != null; p = parent.get(p)) path.add(p.owner + "." + p.name);
            Collections.reverse(path);
            throw new AssertionError(String.join(" -> ", path) + " -> " + member);
        }
    }
    static void enqueue(Ref from, Ref target) {
        if (!classes.containsKey(target.owner) || parent.containsKey(target)) return;
        parent.put(target, from);
        work.add(target);
    }
    static void edge(Ref from, String owner, String name, String desc) {
        check(from, owner + "." + name + desc);
        enqueue(from, new Ref(owner, "<clinit>", "()V"));
        enqueue(from, new Ref(owner, name, desc));
    }
    static void constant(Ref from, Object value) {
        if (value instanceof Handle h) edge(from, h.getOwner(), h.getName(), h.getDesc());
        if (value instanceof Type t) check(from, t.getDescriptor());
    }
    public static void main(String[] args) throws Exception {
        try (var jar = new JarFile(args[0])) {
            for (var entry : Collections.list(jar.entries())) {
                if (!entry.getName().startsWith(ROOT) || !entry.getName().endsWith(".class")) continue;
                var node = new ClassNode();
                try (var stream = jar.getInputStream(entry)) {
                    new ClassReader(stream).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                }
                classes.put(node.name, node);
            }
        }
        for (String root : List.of("ServerCrowdCompute","LevelNavigation","CrowdWater","CrowdGround",
                "CrowdBarrier","CrowdDoors","InvertedZones","CrowdDetour","CrowdSpacing")) {
            for (MethodNode method : classes.get(ROOT + root).methods)
                enqueue(null, new Ref(ROOT + root, method.name, method.desc));
        }
        while (!work.isEmpty()) {
            Ref ref = work.remove();
            ClassNode node = classes.get(ref.owner);
            for (MethodNode m : node.methods) {
                if (!m.name.equals(ref.name) || !m.desc.equals(ref.desc)) continue;
                check(ref, m.desc);
                for (var ins : m.instructions) {
                    if (ins instanceof MethodInsnNode i) edge(ref, i.owner, i.name, i.desc);
                    if (ins instanceof FieldInsnNode i) {
                        check(ref, i.owner + i.desc);
                        enqueue(ref, new Ref(i.owner, "<clinit>", "()V"));
                    }
                    if (ins instanceof TypeInsnNode i) check(ref, i.desc);
                    if (ins instanceof LdcInsnNode i) constant(ref, i.cst);
                    if (ins instanceof InvokeDynamicInsnNode i) {
                        check(ref, i.desc);
                        for (Object arg : i.bsmArgs) constant(ref, arg);
                    }
                }
            }
        }
        System.out.println("Dedicated-server bytecode isolation passed (" + parent.size() + " method references)");
    }
}
