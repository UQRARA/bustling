package dev.bustling;

import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.component.DataComponents;

/** A trigger key only signals intent. Count actual consumption, including delayed inventory updates. */
final class ShotProof {
    private record Reader(Method ammo, Method reloading) {}
    private static final ClassValue<Reader> readers=new ClassValue<>() {
        private Method accessor(Class<?> type,String... keys){
            for(String key:keys)try{return type.getMethod(key,ItemStack.class);}catch(ReflectiveOperationException ignored){}
            return null;
        }
        protected Reader computeValue(Class<?> type){
            return new Reader(accessor(type,"getAmmo","getAmmoCount","getCurrentAmmo","getLoadedAmmo","getRemainingAmmo"),
                accessor(type,"isReloading","isReloadInProgress"));
        }
    };
    // Point Blank 2.x predicts rounds locally and stores a separate count per fire mode.
    private record PointBlank(Method mode,Method ammo,Method state,Method count,Method loading,java.lang.reflect.Field fired){}
    private static final ClassValue<Optional<PointBlank>> pointBlank=new ClassValue<>(){
        @Override protected Optional<PointBlank> computeValue(Class<?> gun){
            if(!gun.getName().startsWith("com.vicmatskiv.pointblank."))return Optional.empty();
            try {
                Method mode=gun.getMethod("getFireModeInstance",ItemStack.class);
                var client=Class.forName("com.vicmatskiv.pointblank.client.GunClientState");
                var stamp=client.getDeclaredField("lastShotFiredTime");
                if(!stamp.trySetAccessible())stamp=null;
                return Optional.of(new PointBlank(mode,gun.getMethod("getAmmo",ItemStack.class,mode.getReturnType()),
                    client.getMethod("getState",Player.class,ItemStack.class,int.class,boolean.class),
                    client.getMethod("getAmmoCount",mode.getReturnType()),client.getMethod("isReloading"),stamp));
            }catch(ReflectiveOperationException|LinkageError|SecurityException ignored){return Optional.empty();}
        }
    };
    private static Object gunState,mode;
    private static long stamp=Long.MIN_VALUE;
    private static boolean blocked;
    private static Player owner;
    private static int slot=-1, ammo=-1;
    private static long tick, trigger=Long.MIN_VALUE;
    private static Object item;
    static void clear(){gunState=mode=null;stamp=Long.MIN_VALUE;blocked=false;item=null;owner=null;ammo=-1;trigger=Long.MIN_VALUE;}
    private static int read(ItemStack s){
        var pb=pointBlank.get(s.getItem().getClass()).orElse(null);
        if(pb!=null)try{
            mode=pb.mode.invoke(null,s);
            gunState=pb.state.invoke(null,owner,s,slot,false);
            stamp=gunState==null||pb.fired==null?Long.MIN_VALUE:pb.fired.getLong(gunState);
            blocked=gunState!=null&&Boolean.TRUE.equals(pb.loading.invoke(gunState));
            if(blocked)return -1;
            Object n=gunState!=null?pb.count.invoke(gunState,mode):pb.ammo.invoke(null,s,mode);
            return n instanceof Number amount?amount.intValue():-1;
        }catch(ReflectiveOperationException|IllegalArgumentException ignored){blocked=true;return -1;}
        var reader=readers.get(s.getItem().getClass());
        try {
            if(reader.reloading!=null&&Boolean.TRUE.equals(reader.reloading.invoke(s.getItem(),s)))return -1;
            if(reader.ammo!=null&&reader.ammo.invoke(s.getItem(),s) instanceof Number n)return n.intValue();
        } catch(ReflectiveOperationException|IllegalArgumentException ignored){return -1;}
        var data=s.get(DataComponents.CUSTOM_DATA);
        if(data!=null) {
            var tag=data.getUnsafe();
            if(tag.getBoolean("reloading")||tag.getBoolean("Reloading"))return -1;
            for(String name:KEYS)if(tag.contains(name,99))return tag.getInt(name);
        }
        return -1;
    }
    private static final String[] KEYS={"Ammo","ammo","AmmoCount","ammoCount","LoadedAmmo","CurrentAmmo"};
    static void prime(Minecraft mc){
        var p=mc.player;
        if(p==null||mc.level==null||mc.screen!=null||p.isSpectator()||!CrowdRagdolls.combatActive()){clear();return;}
        var s=p.getMainHandItem();
        if(s.isEmpty()||!OpenWeapons.isHitscanFirearm(s)){clear();return;}
        long t=mc.level.getGameTime();
        if(owner!=p||item!=s.getItem()||slot!=p.getInventory().selected||t<tick) {
            clear();owner=p;item=s.getItem();slot=p.getInventory().selected;ammo=read(s);
        }
        tick=t;
        if(mc.options.keyAttack.isDown())trigger=t;
    }
    static boolean nativeShotClock(){return gunState!=null&&stamp!=Long.MIN_VALUE;}
    static boolean consumed(int old,int current,long now,long pressed,boolean spectator) {
        return !spectator && old>0 && current>=0 && current<old && pressed!=Long.MIN_VALUE && now>=pressed && now-pressed<=3;
    }
    static boolean observe(Player p,ItemStack s,long now) {
        if(p!=owner||s.getItem()!=item||p.getInventory().selected!=slot){clear();return false;}
        Object before=gunState,oldMode=mode;long last=stamp;
        int count=read(s),prev=ammo;ammo=count;
        if(blocked||p.isSpectator())return false;
        if(gunState!=null&&stamp!=Long.MIN_VALUE){
            if(before!=gunState||!java.util.Objects.equals(mode,oldMode))return false;
            // Only GunClientState.actionFire advances this time. Changes during reload are not shots.
            return stamp!=last&&stamp>=0&&stamp<=now&&now-stamp<=2;
        }
        if(Minecraft.getInstance().options.keyAttack.isDown())trigger=now;
        return consumed(prev,count,now,trigger,p.isSpectator());
    }
}
