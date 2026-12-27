package app.takanawamenntai.nicoid;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Adds only the two player Activity PiP declarations to compiled Android XML. */
public final class PipManifest {
    private static final int SUPPORTS_PIP = 0x010104f7;
    private static int u16(byte[] data, int at) { return (data[at] & 255) | ((data[at + 1] & 255) << 8); }
    private static int u32(byte[] data, int at) { return u16(data, at) | (u16(data, at + 2) << 16); }
    private static void put16(byte[] data, int at, int value) { data[at]=(byte)value;data[at+1]=(byte)(value>>>8); }
    private static void put32(byte[] data, int at, int value) { put16(data,at,value);put16(data,at+2,value>>>16); }
    private static void require(boolean condition) { if (!condition) throw new IllegalStateException("Unsupported official nicoid manifest format"); }
    private static String string(byte[] pool, int index) {
        int start = u32(pool,20) + u32(pool,28 + index * 4);
        int length = u16(pool,start);
        require(length < 0x8000);
        return new String(pool,start+2,length*2,StandardCharsets.UTF_16LE);
    }

    public static byte[] enable(byte[] input) {
        require(u16(input,0)==3 && u16(input,2)==8 && u32(input,4)==input.length);
        List<byte[]> chunks = new ArrayList<>();
        for(int offset=8;offset<input.length;) {
            int size=u32(input,offset+4);
            require(size>=8 && size<=input.length-offset);
            chunks.add(Arrays.copyOfRange(input,offset,offset+size));offset+=size;
        }
        byte[] pool=chunks.get(0), map=chunks.get(1);
        require(u16(pool,0)==1 && u16(pool,2)==28 && u16(map,0)==0x180);
        int count=u32(pool,8), start=u32(pool,20), attrIndex=-1;
        require(u32(pool,12)==0 && u32(pool,16)==0 && start==28+count*4);
        int ids=(map.length-8)/4;
        for(int i=0;i<ids;i++) if(u32(map,8+i*4)==SUPPORTS_PIP) attrIndex=i;
        if(attrIndex<0) {
            String name="supportsPictureInPicture";
            byte[] encoded=name.getBytes(StandardCharsets.UTF_16LE);
            int oldData=pool.length-start;
            byte[] updated=new byte[(pool.length+4+encoded.length+4+3)&~3];
            System.arraycopy(pool,0,updated,0,start);
            put32(updated,start,oldData);
            System.arraycopy(pool,start,updated,start+4,oldData);
            put16(updated,start+4+oldData,name.length());
            System.arraycopy(encoded,0,updated,start+6+oldData,encoded.length);
            put32(updated,4,updated.length);put32(updated,8,count+1);put32(updated,20,start+4);
            attrIndex=count;pool=updated;chunks.set(0,pool);
            map=Arrays.copyOf(map,8+(count+1)*4);put32(map,4,map.length);put32(map,8+count*4,SUPPORTS_PIP);chunks.set(1,map);
        }
        int matches=0;
        for(int n=2;n<chunks.size();n++) {
            byte[] node=chunks.get(n);
            if(u16(node,0)!=0x102 || !"activity".equals(string(pool,u32(node,20))))continue;
            require(u16(node,24)==20 && u16(node,26)==20);
            int size=u16(node,28), namespace=-1;String name="";
            for(int i=0;i<size;i++) {
                int at=36+i*20;
                if("name".equals(string(pool,u32(node,at+4)))) {
                    namespace=u32(node,at);name=string(pool,u32(node,at+8));
                }
            }
            if(!name.equals("com.sauzask.nicoid.NicoidVideoActivity") && !name.equals("com.sauzask.nicoid.intent.NicoidVideoActivityIntent"))continue;
            matches++;require(namespace>=0);
            int insert=size, existing=-1;
            for(int i=0;i<size;i++) {
                int index=u32(node,40+i*20);
                int id=index<ids?u32(map,8+index*4):0;
                if(index==attrIndex)existing=i;
                if(id>SUPPORTS_PIP && insert==size)insert=i;
            }
            if(existing>=0) {
                int at=36+existing*20;
                put32(node,at+8,-1);node[at+15]=0x12;put32(node,at+16,-1);continue;
            }
            int at=36+insert*20;
            byte[] updated=new byte[node.length+20];
            System.arraycopy(node,0,updated,0,at);System.arraycopy(node,at,updated,at+20,node.length-at);
            put32(updated,at,namespace);put32(updated,at+4,attrIndex);put32(updated,at+8,-1);
            put16(updated,at+12,8);updated[at+15]=0x12;put32(updated,at+16,-1);
            put32(updated,4,updated.length);put16(updated,28,size+1);
            for(int offset=30;offset<=34;offset+=2)if(u16(updated,offset)>insert)put16(updated,offset,u16(updated,offset)+1);
            chunks.set(n,updated);
        }
        require(matches==2);
        ByteArrayOutputStream body=new ByteArrayOutputStream();
        for(byte[] chunk:chunks)body.write(chunk,0,chunk.length);
        byte[] output=new byte[8+body.size()];put16(output,0,3);put16(output,2,8);put32(output,4,output.length);
        System.arraycopy(body.toByteArray(),0,output,8,body.size());return output;
    }
}
