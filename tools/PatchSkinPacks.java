import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Connects the skin-pack source classes to the released renderer and initializer. */
public final class PatchSkinPacks implements Opcodes {
    private static final String MOD = "dev/bustling/";
    private static final String PACKS = MOD + "ClientSkinPacks";
    private static final String PRESENCE = MOD + "CrowdPresence";
    private static final String ANIMATION = MOD + "CrowdPlayerAnimation";
    private static final String EMITTER = "L" + MOD + "CrowdData$Emitter;";
    private static final String GHOST = "L" + MOD + "CrowdSampler$Ghost;";
    private static final String ROW = "L" + MOD + "CrowdData$Emitter$MobWeight;";
    private static final String SKIN = "L" + MOD + "SkinLibrary$Skin;";
    private static final String PLAYER_MODEL = "net/minecraft/client/model/PlayerModel";

    private static void common(ClassNode owner) {
        MethodNode init = method(owner, "init");
        InsnList hook = new InsnList();
        hook.add(new VarInsnNode(ALOAD, 0));
        hook.add(new MethodInsnNode(INVOKESTATIC, MOD + "SkinPackNetwork", "init", init.desc, false));
        init.instructions.insert(hook);
    }

    private static void renderer(ClassNode owner) {
        var appearance = method(owner, "pickMobEntry");
        for (var insn : appearance.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(MOD + "AppearanceModes") && call.name.equals("pickMob")) {
                call.owner = MOD + "CrowdRoster";
                call.name = "pick";
            }
        }
        MethodNode pick = method(owner, "pickSkin");
        if (!pick.desc.equals("(" + EMITTER + "ID)" + SKIN)) {
            throw new IllegalStateException("Unexpected skin selection signature");
        }
        pick.instructions.clear();
        pick.localVariables = null;
        pick.instructions.add(new VarInsnNode(ALOAD, 0));
        pick.instructions.add(new VarInsnNode(ILOAD, 1));
        pick.instructions.add(new MethodInsnNode(INVOKESTATIC, PACKS, "selectSkin", "(" + EMITTER + "I)" + SKIN, false));
        pick.instructions.add(new InsnNode(ARETURN));

        int factories = 0;
        for (MethodNode candidate : owner.methods) {
            if (!candidate.name.equals("mobFor")) continue;
            for (AbstractInsnNode insn : candidate.instructions) {
                if (insn instanceof MethodInsnNode call && call.getOpcode() == INVOKESTATIC
                        && call.owner.equals(MOD + "MobMotion") && call.name.equals("instance")) {
                    call.owner = MOD + "YsmClientModels";
                    factories++;
                }
            }
        }
        if (factories != 1) throw new IllegalStateException("Expected one crowd entity factory");

        MethodNode render = method(owner, "onRenderLevel");
        int rowSlot = -1, groupSlot = -1, bufferSlot = -1;
        int ghostSlot = -1;
        int models = 0;
        int ids = 0;
        int animations = 0, equipment = 0;
        int displayOffsets = 0;
        for (AbstractInsnNode insn : render.instructions.toArray()) {
            if (insn instanceof TypeInsnNode type && type.getOpcode() == CHECKCAST
                    && ("L" + type.desc + ";").equals(GHOST)
                    && type.getNext() instanceof VarInsnNode store && store.getOpcode() == ASTORE) {
                ghostSlot = store.var;
            } else if (insn instanceof TypeInsnNode type && type.getOpcode() == CHECKCAST
                    && ("L" + type.desc + ";").equals(EMITTER)
                    && type.getNext() instanceof VarInsnNode store && store.getOpcode() == ASTORE) {
                groupSlot = store.var;
            } else if (insn instanceof MethodInsnNode call && call.name.equals("bufferSource")
                    && call.getNext() instanceof VarInsnNode store && store.getOpcode() == ASTORE) {
                bufferSlot = store.var;
            } else if (insn instanceof MethodInsnNode call && call.owner.equals(MOD + "RenderPolicy")
                    && call.name.equals("render") && groupSlot >= 0 && ghostSlot >= 0) {
                var arguments = new InsnList();
                arguments.add(new VarInsnNode(ALOAD, groupSlot));
                arguments.add(new VarInsnNode(ALOAD, ghostSlot));
                render.instructions.insertBefore(call, arguments);
                call.owner = MOD + "CrowdEquipmentRender";
                call.name = "mob";
                call.desc = call.desc.substring(0, call.desc.length() - 2) + EMITTER + GHOST + ")V";
                equipment++;
            } else if (insn instanceof MethodInsnNode call && call.owner.equals(owner.name) && call.name.equals("pickMobEntry")
                    && call.getNext() instanceof VarInsnNode store && store.getOpcode() == ASTORE) {
                rowSlot = store.var;
            } else if (insn instanceof FieldInsnNode field && field.getOpcode() == GETFIELD
                    && field.owner.equals(MOD + "CrowdData$Emitter$MobWeight") && field.name.equals("id")) {
                render.instructions.insert(field, new MethodInsnNode(INVOKESTATIC, PACKS, "entityId",
                        "(Ljava/lang/String;)Ljava/lang/String;", false));
                ids++;
            } else if (insn instanceof FieldInsnNode field && field.getOpcode() == GETFIELD
                    && field.owner.equals(MOD + "CrowdData$Emitter") && field.name.equals("count")) {
                render.instructions.set(field, new MethodInsnNode(INVOKESTATIC, MOD + "CrowdRoster", "requested", "(" + EMITTER + ")I", false));
            } else if (insn instanceof MethodInsnNode call && call.getOpcode() == INVOKESTATIC
                    && call.owner.equals(MOD + "MobMotion") && call.name.equals("animate")) {
                // The renderer now sets up the scoped equipment before animating the entity.
                render.instructions.insertBefore(call, new InsnNode(POP));
                render.instructions.insertBefore(call, new InsnNode(POP));
                render.instructions.set(call, new InsnNode(POP));
                animations++;
            } else if (insn instanceof MethodInsnNode call && call.owner.equals(MOD + "CrowdNavigation")
                    && call.name.equals("hasActive") && call.desc.equals("(" + EMITTER + ")Z")) {
                // Physical crowd spacing now owns the rendered position as well.
                render.instructions.insertBefore(call, new InsnNode(POP));
                render.instructions.set(call, new InsnNode(ICONST_0));
                displayOffsets++;
            } else if (insn instanceof MethodInsnNode call && call.owner.equals(MOD + "CrowdSampler$Ghost")
                    && call.name.equals("size") && call.desc.equals("()F") && groupSlot >= 0) {
                render.instructions.insertBefore(call, new VarInsnNode(ALOAD, groupSlot));
                render.instructions.set(call, new MethodInsnNode(INVOKESTATIC, MOD + "CrowdSizes", "renderedSize",
                        "(" + GHOST + EMITTER + ")F", false));
            } else if (insn instanceof MethodInsnNode call && call.owner.equals(PLAYER_MODEL)
                    && call.name.equals("renderToBuffer") && rowSlot >= 0 && ghostSlot >= 0 && groupSlot >= 0 && bufferSlot >= 0) {
                InsnList overlay = new InsnList();
                overlay.add(new VarInsnNode(ALOAD, rowSlot));
                overlay.add(new MethodInsnNode(INVOKESTATIC, PACKS, "hasPackSkin", "(" + ROW + ")Z", false));
                overlay.add(new VarInsnNode(ALOAD, ghostSlot));
                overlay.add(new VarInsnNode(ALOAD, groupSlot));
                overlay.add(new VarInsnNode(ALOAD, bufferSlot));
                render.instructions.insertBefore(call, overlay);
                render.instructions.set(call, playerAnimation(call));
                models++;
            }
        }
        if (models != 1 || ids != 1 || animations != 1 || displayOffsets != 1 || equipment != 1) {
            throw new IllegalStateException("Unexpected crowd model, entity animation or spacing hooks");
        }
        presence(render);
        sableRenderSpace(render);
        crowdRange(render);
        // Navigation validates the actual support under the body, including steps and slabs.
        for (var insn : render.instructions.toArray()) {
            if (insn instanceof FieldInsnNode field && field.getOpcode() == GETFIELD
                    && field.owner.equals(MOD + "CrowdData$Emitter") && field.name.equals("groundBlocks")) {
                render.instructions.insertBefore(field, new InsnNode(POP));
                render.instructions.set(field, new InsnNode(ACONST_NULL));
                return;
            }
        }
        throw new IllegalStateException("Missing legacy render-only ground filter");
    }

    private static void crowdRange(MethodNode render) {
        String range = MOD + "CrowdRenderRange";
        int limits = 0, caps = 0, light = 0;
        for (var insn : render.instructions.toArray()) {
            if (insn instanceof FieldInsnNode field && field.getOpcode() == GETFIELD
                    && field.owner.equals(MOD + "CrowdData$Emitter") && field.name.equals("maxDist")) {
                render.instructions.set(field, new MethodInsnNode(INVOKESTATIC, range,
                        "distance", "(" + EMITTER + ")D", false));
                limits++;
            } else if (insn instanceof LdcInsnNode constant && Double.valueOf(160).equals(constant.cst)) {
                constant.cst = 512d;
                caps++;
            } else if (insn instanceof MethodInsnNode call && call.owner.equals("net/minecraft/client/renderer/LevelRenderer")
                    && call.name.equals("getLightColor")) {
                call.owner = range;
                call.name = "light";
                light++;
            }
        }
        if (limits != 2 || caps != 1 || light != 1) throw new IllegalStateException("Unexpected crowd range or light hooks");
    }

    private static void registerCrowdRange(ClassNode owner) {
        int replaced = 0;
        for (var method : owner.methods) for (var insn : method.instructions.toArray()) {
            if (!(insn instanceof InvokeDynamicInsnNode listener)) continue;
            for (int i = 0; i < listener.bsmArgs.length; i++) {
                if (listener.bsmArgs[i] instanceof Handle h && h.getOwner().equals(MOD + "CrowdRenderer")
                        && h.getName().equals("onRenderLevel")) {
                    listener.bsmArgs[i] = new Handle(h.getTag(), MOD + "CrowdRenderRange", "draw", h.getDesc(), false);
                    replaced++;
                }
            }
        }
        if (replaced != 1) throw new IllegalStateException("Missing crowd render listener");
    }

    private static void areaPreviewRange(ClassNode owner) {
        var render = method(owner, "onRenderLevel");
        int layout = -1, replaced = 0;
        for (var insn : render.instructions.toArray()) {
            if (insn instanceof TypeInsnNode cast && cast.getOpcode() == CHECKCAST
                    && ("L" + cast.desc + ";").equals(EMITTER) && cast.getNext() instanceof VarInsnNode store) {
                layout = store.var;
            } else if (insn instanceof MethodInsnNode call && call.owner.equals(owner.name) && call.name.equals("farFrom")) {
                if (layout < 0) throw new IllegalStateException("Missing area layout for preview distance");
                render.instructions.insertBefore(call, new InsnNode(POP));
                render.instructions.insertBefore(call, new VarInsnNode(ALOAD, layout));
                render.instructions.set(call, new MethodInsnNode(INVOKESTATIC, MOD + "LayoutSurface",
                        "previewFar", "(Lnet/minecraft/world/phys/Vec3;" + EMITTER + ")Z", false));
                replaced++;
            }
        }
        if (replaced != 1) throw new IllegalStateException("Missing area preview distance hook");
    }

    private static void mobAnimation(ClassNode owner) {
        var animate = method(owner, "animate");
        String walk = "net/minecraft/world/entity/WalkAnimationState";
        int active = 0, steps = 0;
        for (var insn : animate.instructions.toArray()) {
            if (!(insn instanceof MethodInsnNode call)) continue;
            if (call.owner.equals(MOD + "WorldSystem") && call.name.equals("active") && call.desc.equals("(DDD)Z")) {
                var actor = new InsnList();
                actor.add(new VarInsnNode(ALOAD, 1));
                actor.add(new VarInsnNode(ALOAD, 2));
                animate.instructions.insertBefore(call, actor);
                call.owner = MOD + "CrowdNavigation";
                call.name = "activeAnimation";
                call.desc = "(DDD" + EMITTER + GHOST + ")Z";
                active++;
            } else if (call.owner.equals(walk) && call.name.equals("update") && call.desc.equals("(FF)V")) {
                var actor = new InsnList();
                actor.add(new VarInsnNode(ALOAD, 1));
                actor.add(new VarInsnNode(ALOAD, 2));
                animate.instructions.insertBefore(call, actor);
                animate.instructions.set(call, new MethodInsnNode(INVOKESTATIC, MOD + "CrowdNavigation", "animateWalk",
                        "(L" + walk + ";FF" + EMITTER + GHOST + ")V", false));
                steps++;
            }
        }
        if (active != 1 || steps == 0) throw new IllegalStateException("Missing crowd movement animation hooks");
    }

    private static void polygonSurface(ClassNode owner) {
        var commit = method(owner, "commitArea");
        commit.instructions.clear();
        commit.tryCatchBlocks.clear();
        commit.localVariables = null;
        commit.instructions.add(new MethodInsnNode(INVOKESTATIC, owner.name, "draft", "()" + LIST, false));
        commit.instructions.add(new MethodInsnNode(INVOKESTATIC, MOD + "AreaPlacement", "commit", "(" + LIST + ")V", false));
        commit.instructions.add(new InsnNode(RETURN));
        var draft = method(owner, "drawDraft");
        draft.instructions.clear();
        draft.tryCatchBlocks.clear();
        draft.localVariables = null;
        for (int argument = 0; argument < 4; argument++) draft.instructions.add(new VarInsnNode(ALOAD, argument));
        draft.instructions.add(new MethodInsnNode(INVOKESTATIC, MOD + "AreaPlacement", "drawDraft", draft.desc, false));
        draft.instructions.add(new InsnNode(RETURN));
        var draw = method(owner, "drawRegion");
        int heights = 0;
        for (var insn : draw.instructions.toArray()) {
            if (!(insn instanceof VarInsnNode height) || height.getOpcode() != FLOAD
                    || !(height.getNext() instanceof VarInsnNode point) || point.getOpcode() != ALOAD
                    || point.getNext().getOpcode() != ICONST_2 || height.getPrevious().getOpcode() != D2F) continue;
            draw.instructions.insertBefore(height, new VarInsnNode(ALOAD, point.var));
            draw.instructions.set(height, new MethodInsnNode(INVOKESTATIC, MOD + "LayoutSurface", "renderHeight", "([D)F", false));
            heights++;
        }
        if (heights != 4) throw new IllegalStateException("Unexpected polygon triangle vertices: " + heights);
    }

    private static void sableRenderSpace(MethodNode render) {
        String space = MOD + "CrowdRenderSpace";
        String vector = "net/minecraft/world/phys/Vec3";
        String pose = "com/mojang/blaze3d/vertex/PoseStack";
        int camera = -1, row = -1, selections = 0, coordinates = 0, translations = 0, shadows = 0;
        boolean actor = false, lookup = false;
        for (var insn : render.instructions.toArray()) {
            if (insn instanceof TypeInsnNode cast && cast.getOpcode() == CHECKCAST
                    && ("L" + cast.desc + ";").equals(EMITTER) && cast.getNext() instanceof VarInsnNode store) {
                row = store.var;
            } else if (insn instanceof MethodInsnNode call) {
                if (call.owner.equals("net/minecraft/client/Camera") && call.name.equals("getPosition")
                        && call.getNext() instanceof VarInsnNode store) {
                    camera = store.var;
                } else if (call.owner.equals(MOD + "CrowdNavigation") && call.name.equals("sample")) {
                    if (camera < 0 || row < 0) throw new IllegalStateException("Missing crowd render camera or layout");
                    var select = new InsnList();
                    select.add(new VarInsnNode(ALOAD, row));
                    select.add(new VarInsnNode(ALOAD, camera));
                    select.add(new MethodInsnNode(INVOKESTATIC, space, "select", "(" + EMITTER + "L" + vector + ";)V", false));
                    render.instructions.insertBefore(call, select);
                    selections++;
                } else if (call.owner.equals(MOD + "CrowdNavigation") && call.name.equals("resolve")) {
                    actor = lookup = true;
                } else if (call.owner.equals(PRESENCE) && call.name.equals("visible")) {
                    lookup = false;
                } else if (actor && call.owner.equals(pose) && call.name.equals("translate") && call.desc.equals("(DDD)V")) {
                    render.instructions.set(call, new MethodInsnNode(INVOKESTATIC, space, "translate", "(L" + pose + ";DDD)V", false));
                    translations++;
                } else if (call.owner.equals(MOD + "RenderPolicy") && call.name.equals("groundShadow")) {
                    call.owner = space;
                    shadows++;
                } else if (call.owner.equals(MOD + "CachedShadowCaster") && call.name.equals("endFrame")) {
                    render.instructions.insertBefore(call, new MethodInsnNode(INVOKESTATIC, space, "clear", "()V", false));
                }
            } else if (lookup && insn instanceof FieldInsnNode field && field.owner.equals(vector) && field.desc.equals("D")) {
                render.instructions.insertBefore(field, new MethodInsnNode(INVOKESTATIC, space, "camera", "(L" + vector + ";)L" + vector + ";", false));
                coordinates++;
            }
        }
        if (selections != 1 || coordinates != 3 || translations != 2 || shadows != 2) {
            throw new IllegalStateException("Unexpected crowd transform hooks: " + selections + "/" + coordinates + "/" + translations + "/" + shadows);
        }
    }

    private static void groundShadowCamera(ClassNode owner) {
        var method = method(owner, "groundShadow");
        String vector = "Lnet/minecraft/world/phys/Vec3;";
        for (var insn : method.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.owner.equals("net/minecraft/client/Camera")
                    && call.name.equals("getPosition")) {
                method.instructions.insert(call, new MethodInsnNode(INVOKESTATIC, MOD + "CrowdRenderSpace", "camera",
                        "(" + vector + ")" + vector, false));
                return;
            }
        }
        throw new IllegalStateException("Missing contact shadow camera");
    }

    private static MethodInsnNode playerAnimation(MethodInsnNode call) {
        return new MethodInsnNode(INVOKESTATIC, ANIMATION, "renderPlayer",
                "(L" + PLAYER_MODEL + ";" + call.desc.substring(1, call.desc.length() - 2) + "Z" + GHOST + EMITTER + "Lnet/minecraft/client/renderer/MultiBufferSource;)V", false);
    }

    private static void presence(MethodNode render) {
        int groupReads = 0, groupSlot = -1, ghostSlot = -1, views = 0;
        for (AbstractInsnNode insn : render.instructions.toArray()) {
            if (insn instanceof FieldInsnNode field && field.owner.equals(MOD + "CrowdData")
                    && field.name.equals("EMITTERS") && field.getOpcode() == GETSTATIC) {
                if (++groupReads == 1) {
                    render.instructions.insertBefore(field, new VarInsnNode(ALOAD, 0));
                    render.instructions.insertBefore(field, new MethodInsnNode(INVOKESTATIC, PRESENCE, "begin",
                            "(Lnet/neoforged/neoforge/client/event/RenderLevelStageEvent;)V", false));
                }
            } else if (insn instanceof TypeInsnNode type && type.getOpcode() == CHECKCAST
                    && type.getNext() instanceof VarInsnNode store && store.getOpcode() == ASTORE) {
                if (("L" + type.desc + ";").equals(EMITTER)) groupSlot = store.var;
                if (("L" + type.desc + ";").equals(GHOST)) ghostSlot = store.var;
            } else if (insn instanceof MethodInsnNode call
                    && call.owner.equals("net/minecraft/client/renderer/culling/Frustum") && call.name.equals("isVisible")) {
                if (groupSlot < 0 || ghostSlot < 0) throw new IllegalStateException("Missing crowd visibility locals");
                render.instructions.insertBefore(insn, new VarInsnNode(ALOAD, groupSlot));
                render.instructions.insertBefore(insn, new VarInsnNode(ALOAD, ghostSlot));
                render.instructions.set(insn, new MethodInsnNode(INVOKESTATIC, PRESENCE, "visible",
                        "(L" + call.owner + ";Lnet/minecraft/world/phys/AABB;" + EMITTER + GHOST + ")Z", false));
                views++;
            }
        }
        if (groupReads != 2 || views != 1) {
            throw new IllegalStateException("Unexpected crowd render structure for visibility retention");
        }
    }

    private static void layoutRaycast(ClassNode owner) {
        for (String name : new String[]{"place", "openToolPanel", "openEditPanel"}) {
            int hooks = 0;
            for (AbstractInsnNode insn : method(owner, name).instructions.toArray()) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(owner.name) && call.name.equals("raycast")) {
                    call.owner = MOD + "ToolAim";
                    call.name = name.equals("place") ? "placementRay" : "layoutRay";
                    hooks++;
                }
            }
            if (hooks != 1) throw new IllegalStateException("Expected one layout raycast in " + name);
        }
    }

    private static final String CONFIG = MOD + "ToolConfig";
    private static final String LIST = "Ljava/util/List;";

    private static void nodeGeometry(ClassNode owner) {
        int reads = 0;
        for (MethodNode method : owner.methods) {
            String hook = switch (owner.name.substring(MOD.length())) {
                case "CrowdBounds", "CrowdFlow", "DeleteTool" -> "NodeGeometry";
                case "SelectionRenderer" -> method.name.equals("onRenderLevel") ? "NodeTool" : null;
                case "PolygonTool" -> switch (method.name) {
                    case "drawRegion" -> "NodeTool";
                    case "distance" -> "NodeGeometry";
                    default -> null;
                };
                default -> null;
            };
            if (hook == null) continue;
            int polygonLocal = -1;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof FieldInsnNode field && field.getOpcode() == GETFIELD
                        && field.owner.equals(MOD + "CrowdData$Emitter") && field.desc.equals(LIST)
                        && (field.name.equals("path") || field.name.equals("polygon"))) {
                    String name = field.name;
                    if (hook.equals("NodeTool")) {
                        name = field.name.equals("path") ? "previewPath" : "previewPolygon";
                        if (name.equals("previewPolygon") && field.getNext() instanceof VarInsnNode store
                                && store.getOpcode() == ASTORE) polygonLocal = store.var;
                    }
                    method.instructions.set(field, new MethodInsnNode(INVOKESTATIC, MOD + hook, name,
                            "(" + EMITTER + ")" + LIST, false));
                    reads++;
                }
                if (owner.name.equals(MOD + "SelectionRenderer") && insn instanceof MethodInsnNode call
                        && call.owner.equals(MOD + "SelectionVisuals") && call.name.equals("visibleEmitter")) {
                    call.owner = MOD + "NodeTool";
                }
                if (method.name.equals("drawRegion") && insn instanceof MethodInsnNode call) {
                    if (call.owner.equals(MOD + "CrowdBounds") && call.name.equals("polygon")) {
                        call.owner = MOD + "NodeTool";
                        call.name = "hasPolygon";
                    }
                    if (call.owner.equals("java/util/Map") && call.name.equals("computeIfAbsent")) {
                        method.instructions.set(call, new MethodInsnNode(INVOKESTATIC, MOD + "NodeTool", "triangles",
                                "(Ljava/util/Map;" + EMITTER + "Ljava/util/function/Function;)" + LIST, false));
                    }
                    if (call.owner.equals(MOD + "SelectionRenderer") && call.name.equals("marker")) {
                        if (polygonLocal < 0) throw new IllegalStateException("Missing polygon contour local");
                        marker(method, call, polygonLocal);
                    }
                }
            }
        }
        if (reads == 0) throw new IllegalStateException("No geometry reads in " + owner.name);
    }

    private static void plannerBounds(ClassNode owner) {
        nodeGeometry(owner);
        for (MethodNode method : owner.methods) {
            if (!method.name.equals("inside") && !method.name.equals("segment") && !method.name.equals("project")) continue;
            if (!method.desc.startsWith("(" + EMITTER)) continue;
            var enter = new LabelNode();
            var guard = new InsnList();
            guard.add(new VarInsnNode(ALOAD, 0));
            guard.add(new MethodInsnNode(INVOKESTATIC, MOD + "NodeGeometry", "openBoundary", "(" + EMITTER + ")Z", false));
            guard.add(new JumpInsnNode(IFEQ, enter));
            boolean project = method.name.equals("project");
            guard.add(new InsnNode(project ? ACONST_NULL : ICONST_0));
            guard.add(new InsnNode(project ? ARETURN : IRETURN));
            guard.add(enter);
            guard.add(new FrameNode(F_SAME, 0, null, 0, null));
            method.instructions.insert(guard);
        }
    }

    private static void nodeFlow(ClassNode owner) {
        nodeGeometry(owner);
        var create = method(owner, "create");
        int initialLanes = 0;
        for (var instruction : create.instructions.toArray()) {
            if (instruction instanceof FieldInsnNode lane && lane.getOpcode() == PUTFIELD
                    && lane.owner.equals(MOD + "CrowdFlow$State") && lane.name.equals("lane")) {
                var seedLane = new InsnList();
                seedLane.add(new InsnNode(POP2));
                seedLane.add(new VarInsnNode(ALOAD, 0));
                seedLane.add(new VarInsnNode(ILOAD, 1));
                seedLane.add(new MethodInsnNode(INVOKESTATIC, MOD + "NodeGeometry", "initialLane", "(" + EMITTER + "I)D", false));
                create.instructions.insertBefore(lane, seedLane);
                initialLanes++;
            }
        }
        if (initialLanes != 1) throw new IllegalStateException("Missing initial flow lane");
        MethodNode at = method(owner, "at");
        at.access &= ~ACC_PRIVATE;
        for (AbstractInsnNode instruction : at.instructions.toArray()) {
            if (!(instruction instanceof FieldInsnNode field) || field.getOpcode() != GETFIELD
                    || !field.owner.equals(MOD + "CrowdFlow$State") || !field.name.equals("direction")) continue;
            AbstractInsnNode cast = field.getNext(), offset = cast.getNext();
            if (cast.getOpcode() != I2D || offset.getOpcode() != DMUL) {
                throw new IllegalStateException("Unexpected flow lane offset expression");
            }
            InsnList hook = new InsnList();
            hook.add(new VarInsnNode(ALOAD, 0));
            hook.add(new VarInsnNode(DLOAD, 2));
            hook.add(new MethodInsnNode(INVOKESTATIC, MOD + "NodeGeometry", "lane", "(D" + EMITTER + "D)D", false));
            var keepLane = new InsnNode(POP2);
            at.instructions.set(offset, keepLane);
            at.instructions.insert(keepLane, hook);
            return;
        }
        throw new IllegalStateException("Missing flow lane offset");
    }

    private static void marker(MethodNode method, MethodInsnNode call, int contourLocal) {
        method.instructions.insertBefore(call, new VarInsnNode(ALOAD, contourLocal));
        call.owner = MOD + "NodeTool";
        call.name = "markControl";
        call.desc = call.desc.replace(")V", LIST + ")V");
    }

    private static void nodePathPreview(ClassNode owner) {
        MethodNode draw = method(owner, "drawPath");
        for (AbstractInsnNode insn : draw.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(MOD + "SelectionRenderer")
                    && call.name.equals("marker")) marker(draw, call, 3);
        }
    }

    private static void replaceWithModeHelper(MethodNode method, String helper, String desc, AbstractInsnNode load) {
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        method.localVariables = null;
        if (load != null) method.instructions.add(load);
        method.instructions.add(new MethodInsnNode(INVOKESTATIC, MOD + "ToolModeUi", helper, desc, false));
        method.instructions.add(new InsnNode(desc.endsWith("I") ? IRETURN : ARETURN));
    }

    private static void nodeModeTooltip(ClassNode owner) {
        var candidates = owner.methods.stream().filter(method -> method.name.startsWith("lambda$")
                && method.desc.equals("()Ljava/lang/String;")
                && java.util.Arrays.stream(method.instructions.toArray()).anyMatch(PatchSkinPacks::modeField)).toList();
        if (candidates.size() != 1) throw new IllegalStateException("Unexpected region tooltip");
        replaceWithModeHelper(candidates.getFirst(), "currentLabel", "()Ljava/lang/String;", null);
    }

    private static boolean modeField(AbstractInsnNode insn) {
        return insn instanceof FieldInsnNode field && field.getOpcode() == GETSTATIC
                && field.owner.equals(CONFIG) && field.name.equals("mode");
    }

    private static void toolModifier(ClassNode owner) {
        int count = 0;
        for (MethodNode method : owner.methods) {
            for (var insn : method.instructions.toArray()) {
                if (insn instanceof MethodInsnNode call
                        && call.owner.equals("net/minecraft/client/gui/screens/Screen")
                        && call.name.equals("hasShiftDown") && call.desc.equals("()Z")) {
                    call.name = "hasAltDown";
                    count++;
                }
            }
        }
        if (count == 0) throw new IllegalStateException("No tool modifier hooks in " + owner.name);
    }

    private static void pathEditorHook(ClassNode owner, String methodName, String helper, int local, int result) {
        MethodNode edit = method(owner, methodName);
        edit.instructions.clear();
        edit.tryCatchBlocks.clear();
        edit.localVariables = null;
        if (local >= 0) edit.instructions.add(new VarInsnNode(ALOAD, local));
        edit.instructions.add(new MethodInsnNode(INVOKESTATIC, MOD + "PathContinuation", helper, edit.desc, false));
        edit.instructions.add(new InsnNode(result));
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    private static void redirectObjects(ClassNode owner, String name, int references, boolean weight) {
        var target = method(owner, name);
        target.instructions.clear();
        target.tryCatchBlocks.clear();
        target.localVariables = null;
        for (int local = 0; local < references; local++) target.instructions.add(new VarInsnNode(ALOAD, local));
        if (weight) target.instructions.add(new VarInsnNode(DLOAD, references));
        target.instructions.add(new MethodInsnNode(INVOKESTATIC, MOD + "ObjectEntries", name, target.desc, false));
        target.instructions.add(new InsnNode(RETURN));
    }

    private static void toolSpeedSettings(ClassNode owner) {
        int replaced = 0;
        for (var target : owner.methods) for (var insn : target.instructions.toArray()) {
            if (!(insn instanceof FieldInsnNode store) || !store.name.equals("speed")) continue;
            var load = insn.getPrevious();
            if (store.getOpcode() == PUTFIELD && store.owner.equals(MOD + "CrowdData$Emitter")) {
                boolean reset = load.getOpcode() == DCONST_1 && owner.name.equals(MOD + "ToolDefaults");
                boolean apply = load instanceof FieldInsnNode field && field.getOpcode() == GETSTATIC
                        && field.owner.equals(CONFIG) && field.name.equals("speed");
                if (!reset && !apply) continue;
                target.instructions.remove(load);
                target.instructions.set(store, new MethodInsnNode(INVOKESTATIC, reset ? MOD + "CrowdSpeed" : CONFIG,
                        reset ? "reset" : "applySpeed", "(" + EMITTER + ")V", false));
                replaced++;
            } else if (store.getOpcode() == PUTSTATIC && store.owner.equals(CONFIG)) {
                boolean reset = load.getOpcode() == DCONST_1 && owner.name.equals(MOD + "ToolDefaults");
                boolean read = load instanceof FieldInsnNode field && field.getOpcode() == GETFIELD
                        && field.owner.equals(MOD + "CrowdData$Emitter") && field.name.equals("speed");
                if (!reset && !read) continue;
                target.instructions.remove(load);
                target.instructions.set(store, new MethodInsnNode(INVOKESTATIC, CONFIG,
                        reset ? "resetSpeed" : "readSpeed", reset ? "()V" : "(" + EMITTER + ")V", false));
                replaced++;
            }
        }
        if (replaced != (owner.name.equals(MOD + "SelectionTool") ? 1 : 2)) {
            throw new IllegalStateException("Missing speed assignments in " + owner.name + ": " + replaced);
        }
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[1]);
        try (ZipFile base = new ZipFile(args[0])) {
            for (String simpleName : new String[]{"CommonInit", "CrowdRenderer", "MobMotion", "RenderPolicy", "ClientOnly",
                    "CrowdData$Emitter", "CrowdFlow", "CrowdFlow$State", "CrowdBounds", "DeleteTool", "SelectionRenderer", "SelectionVisuals",
                    "PolygonTool", "SelectionTool", "ToolDefaults", "ClientInit", "EditTool",
                    "CrowdData$Emitter$MobWeight", "AppearanceModes"}) {
                String name = MOD + simpleName + ".class";
                ClassNode node = new ClassNode();
                try (var input = base.getInputStream(base.getEntry(name))) {
                    new ClassReader(input).accept(node, 0);
                }
                switch (simpleName) {
                    case "CommonInit" -> common(node);
                    case "CrowdRenderer" -> renderer(node);
                    case "MobMotion" -> mobAnimation(node);
                    case "RenderPolicy" -> groundShadowCamera(node);
                    case "ClientOnly" -> layoutRaycast(node);
                    case "CrowdData$Emitter$MobWeight" ->
                            node.fields.add(new FieldNode(ACC_PUBLIC, "entryId", "Ljava/lang/String;", null, null));
                    case "AppearanceModes" -> redirectObjects(node, "addMob", 4, false);
                    case "ToolDefaults" -> toolSpeedSettings(node);
                    case "CrowdData$Emitter" -> {
                        node.fields.add(new FieldNode(ACC_PUBLIC, "speedMin", "Ljava/lang/Double;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "speedMax", "Ljava/lang/Double;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "nodeRadii", "Ljava/util/Map;",
                                "Ljava/util/Map<Ljava/lang/Integer;Ljava/lang/Double;>;", null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "pathJunctions", "Ljava/util/Map;",
                                "Ljava/util/Map<Ljava/lang/Integer;Ljava/lang/String;>;", null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "branchAt", "Ljava/lang/String;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "branchEndAt", "Ljava/lang/String;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "openBoundary", "Ljava/lang/Boolean;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "subLevel", "Ljava/util/UUID;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "pointType", "Ljava/lang/String;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "pointWeight", "Ljava/lang/Double;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "pointRadius", "Ljava/lang/Double;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "pointStay", "Ljava/lang/Integer;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "pointYaw", "Ljava/lang/Double;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "spawnTarget", "Ljava/lang/String;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "spawnCount", "Ljava/lang/Integer;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "spawnMode", "Ljava/lang/String;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "waypointChain", "Ljava/lang/String;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "waypointOrder", "Ljava/lang/Integer;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "waypointClosed", "Ljava/lang/Boolean;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "equipment", "Ldev/bustling/CrowdLoadouts$Profile;", null, null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "teams", LIST,
                                "Ljava/util/List<Ldev/bustling/CrowdTeams$Team;>;", null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "objectSizes", "Ljava/util/Map;",
                                "Ljava/util/Map<Ljava/lang/String;Ljava/lang/String;>;", null));
                        node.fields.add(new FieldNode(ACC_PUBLIC, "inverted", "Ljava/lang/Boolean;", null, null));
                    }
                    case "CrowdFlow" -> nodeFlow(node);
                    case "CrowdFlow$State" -> node.fields.add(new FieldNode(ACC_PUBLIC, "branchRoute",
                            "Ldev/bustling/PathBranches$Route;", null, null));
                    case "CrowdBounds" -> plannerBounds(node);
                    case "DeleteTool" -> nodeGeometry(node);
                    case "SelectionRenderer" -> {
                        nodeGeometry(node);
                        areaPreviewRange(node);
                    }
                    case "PolygonTool" -> {
                        toolModifier(node);
                        polygonSurface(node);
                        nodeGeometry(node);
                        pathEditorHook(node, "pathPoint", "place", 0, IRETURN);
                    }
                    case "SelectionTool" -> {
                        toolSpeedSettings(node);
                        pathEditorHook(node, "pathPoints", "preview", -1, ARETURN);
                        pathEditorHook(node, "finishPath", "finish", 0, RETURN);
                        MethodNode slowdown = method(node, "slowPlayerInCrowd");
                        for (var insn : slowdown.instructions.toArray()) {
                            if (insn instanceof FieldInsnNode field && field.getOpcode() == GETFIELD
                                    && field.owner.equals(MOD + "CrowdData$Emitter") && field.name.equals("enabled")) {
                                slowdown.instructions.set(field, new MethodInsnNode(INVOKESTATIC, MOD + "NodeGeometry",
                                        "activeLayout", "(" + EMITTER + ")Z", false));
                            }
                        }
                    }
                    case "SelectionVisuals" -> nodePathPreview(node);
                    case "EditTool" -> {
                        toolSpeedSettings(node);
                        redirectObjects(node, "removeMob", 2, false);
                        redirectObjects(node, "setMobWeightByKey", 2, true);
                        for (var method : node.methods) {
                            for (var insn : method.instructions.toArray()) {
                                if (insn instanceof FieldInsnNode field && field.getOpcode() == PUTSTATIC
                                        && field.owner.equals(node.name) && field.name.equals("selected")
                                        && field.desc.equals(EMITTER)) {
                                    method.instructions.insertBefore(field, new MethodInsnNode(INVOKESTATIC,
                                            MOD + "PathBranches", "owner", "(" + EMITTER + ")" + EMITTER, false));
                                }
                            }
                        }
                    }
                    case "ClientInit" -> {
                        toolModifier(node);
                        nodeModeTooltip(node);
                        registerCrowdRange(node);
                    }
                    default -> throw new IllegalStateException(simpleName);
                }
                var writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
                node.accept(writer);
                Path target = output.resolve(name);
                Files.createDirectories(target.getParent());
                Files.write(target, writer.toByteArray());
            }
        }
    }
}
