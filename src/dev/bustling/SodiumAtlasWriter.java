package dev.bustling;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** Only resolved on clients with the Sodium API. Never mutate the shared input vertex stream. */
final class SodiumAtlasWriter extends ClientSkinPacks.AtlasVertexConsumer implements VertexBufferWriter {
    public boolean canUseIntrinsics(){return VertexBufferWriter.tryOf(delegate)!=null;}
    public boolean canUseIntrinsics(VertexFormat format){return VertexBufferWriter.tryOf(delegate,format)!=null;}
    public void push(MemoryStack stack,long source,int count,VertexFormat format){
        if(count<=0)return;
        VertexBufferWriter dest=VertexBufferWriter.tryOf(delegate,format);
        if(dest==null)throw new IllegalStateException("Invalid Sodium vertex sink");
        int stride=format.getVertexSize(),uv=format.getOffset(VertexFormatElement.UV0);
        if(uv<0||uv+8>stride){dest.push(stack,source,count,format);return;}
        int cap=Math.max(1,4096/stride);
        for(int i=0;i<count;i+=cap){
            int n=Math.min(count-i,cap);
            stack.push();
            try{
                long buf=stack.nmalloc(8,n*stride);
                MemoryUtil.memCopy(source+(long)i*stride,buf,(long)n*stride);
                for(int j=0;j<n;j++){
                    long p=buf+(long)j*stride+uv;
                    MemoryUtil.memPutFloat(p,u0+MemoryUtil.memGetFloat(p)*cell);
                    MemoryUtil.memPutFloat(p+4,v0+MemoryUtil.memGetFloat(p+4)*cell);
                }
                dest.push(stack,buf,n,format);
            }finally{stack.pop();}
        }
    }
}
