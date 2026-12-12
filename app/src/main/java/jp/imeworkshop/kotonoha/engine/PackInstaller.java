package jp.imeworkshop.kotonoha.engine;

import jp.codex.d8.PhoneTrace;
import android.content.Context;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import org.json.JSONObject;

final class PackInstaller {
    static final String MANIFEST_SHA = "5fe41894b9b39357764dcbdfed739e68d84b321b20cddf469453a8b978f0a8c4";

    // Previous manifest identifies only a generated model pack, never user data.
    static final String PREVIOUS_MANIFEST_SHA = "3eb91ba5ded868c836fddd59260d8e0e5722a4cb458383be871fa3d8a0f4018b";
    private static void retirePreviousPack(Context context, Path current) {
        Path base=context.getNoBackupFilesDir().toPath().toAbsolutePath().normalize();
        Path previous=base.resolve("pack-"+PREVIOUS_MANIFEST_SHA).normalize();
        if (!previous.getParent().equals(base) || previous.equals(current.toAbsolutePath().normalize())) return;
        try {
            // No FOLLOW_LINKS: a link inside the cache is removed, never traversed.
            if (Files.isSymbolicLink(previous)) { Files.deleteIfExists(previous); return; }
            if (!Files.isDirectory(previous, LinkOption.NOFOLLOW_LINKS)) return;
            Files.walkFileTree(previous,new SimpleFileVisitor<Path>() {
                @Override public FileVisitResult visitFile(Path file,BasicFileAttributes attrs) throws IOException {
                    Files.delete(file); return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult postVisitDirectory(Path dir,IOException error) throws IOException {
                    if(error!=null)throw error;
                    Files.delete(dir); return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException | SecurityException ignored) {
            // New verified pack remains usable; a locked old cache is never selected.
        }
    }

    static String hex(byte[] data) {
        char[] out = new char[data.length*2];
        char[] digits = "0123456789abcdef".toCharArray();
        for (int i=0;i<data.length;i++) {
            out[i*2]=digits[(data[i]&255)>>>4];
            out[i*2+1]=digits[data[i]&15];
        }
        return new String(out);
    }

    static JSONObject settings(Context context,String file,String sha) throws Exception {
        try (InputStream in=context.getAssets().open(file);
             ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buf=new byte[8192];
            for(int n;(n=in.read(buf))!=-1;)out.write(buf,0,n);
            byte[] bytes=out.toByteArray();
            if(!sha.equals(hex(MessageDigest.getInstance("SHA-256").digest(bytes))))
                throw new IOException("Unexpected bundled configuration");
            return new JSONObject(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    // Only one installation at a time, including a newly created IME service sharing the process.
    // Complete the initial install even if the triggering keystroke was superseded.
    static synchronized Path ensure(Context context) throws Exception {
        PhoneTrace.point("pack_begin");
        JSONObject files=settings(context,"model-files.json",MANIFEST_SHA);
        Path root=context.getNoBackupFilesDir().toPath().resolve("pack-"+MANIFEST_SHA);
        Files.createDirectories(root);
        Path done=root.resolve("complete");
        if(Files.isRegularFile(done)){
            boolean ready=true;
            for(Iterator<String> it=files.keys();it.hasNext();){
                String key=it.next();Path path=root.resolve(key);
                if(!Files.isRegularFile(path)||Files.size(path)!=files.getJSONObject(key).getLong("bytes")){ready=false;break;}
            }
            if(ready){retirePreviousPack(context,root);PhoneTrace.point("pack_cached");return root;}
            Files.delete(done);
        }
        PhoneTrace.point("pack_extract_begin");
        long readNs=0,writeNs=0,hashNs=0;
        Set<String> seen=new HashSet<>();
        byte[] buffer=new byte[65536];
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(context.getAssets().open("models.zip")))){
            for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){
                String key=entry.getName();Path dest=root.resolve(key).normalize();
                if(!files.has(key)||!seen.add(key)||!dest.startsWith(root))throw new IOException("Unexpected model entry");
                Files.createDirectories(dest.getParent());
                Path tmp=dest.resolveSibling(dest.getFileName()+".part");
                JSONObject spec=files.getJSONObject(key);long size=spec.getLong("bytes"),count=0;
                MessageDigest digest=MessageDigest.getInstance("SHA-256");
                try{
                    try(OutputStream file=new BufferedOutputStream(new FileOutputStream(tmp.toFile()))){
                        for(;;){
                            long phase=PhoneTrace.tick(); int n=zip.read(buffer);
                            if(phase!=0)readNs+=System.nanoTime()-phase;
                            if(n<0)break;
                            count+=n;if(count>size)throw new IOException("Oversized model entry");
                            phase=PhoneTrace.tick();digest.update(buffer,0,n);
                            if(phase!=0)hashNs+=System.nanoTime()-phase;
                            phase=PhoneTrace.tick();file.write(buffer,0,n);
                            if(phase!=0)writeNs+=System.nanoTime()-phase;
                        }
                    }
                    if(count!=size||!spec.getString("sha256").equals(hex(digest.digest())))
                        throw new IOException("Model verification failed");
                    Files.move(tmp,dest,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                }finally{Files.deleteIfExists(tmp);}
            }
        }
        if(seen.size()!=files.length())throw new IOException("Missing model entry");
        Files.createFile(done);
        retirePreviousPack(context,root);
        PhoneTrace.measure("zip_read_inflate",readNs*1e-6);
        PhoneTrace.measure("zip_buffered_write",writeNs*1e-6);
        PhoneTrace.measure("sha256_update",hashNs*1e-6);
        PhoneTrace.point("pack_verified");
        return root;
    }
    private PackInstaller(){}
}
