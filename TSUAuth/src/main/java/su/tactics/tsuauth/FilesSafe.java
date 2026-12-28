package su.tactics.tsuauth;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.*;
final class FilesSafe {
    static void put(Path file, byte[] bytes) throws IOException {
        Path dir=file.getParent(); Path tmp=Files.createTempFile(dir,".write-", ".tmp");
        try {
            if(Files.getFileAttributeView(tmp,PosixFileAttributeView.class)!=null) Files.setPosixFilePermissions(tmp,PosixFilePermissions.fromString("rw-------"));
            try(var f=FileChannel.open(tmp,StandardOpenOption.WRITE)){var buf=java.nio.ByteBuffer.wrap(bytes);while(buf.hasRemaining())f.write(buf);f.force(true);}
            Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(tmp);}
    }
    private FilesSafe(){}
}
