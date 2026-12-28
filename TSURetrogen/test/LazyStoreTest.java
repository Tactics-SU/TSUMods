package su.tactics.retrogen;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** Independently construct chain preimages and frames; never use production encoding to make expected bytes. */
public final class LazyStoreTest {
    static final UUID ID=UUID.fromString("12345678-1234-1234-1234-123456789abc");
    static final String INDEX="a".repeat(64), POLICY="b".repeat(64);
    static final HexFormat HEX=HexFormat.of();
    interface Checked { void run() throws IOException; }
    static void refused(Checked f) throws IOException {
        try { f.run(); throw new AssertionError("unexpected success"); } catch(IOException expected) {}
    }
    static void check(boolean ok) { if(!ok) throw new AssertionError(); }
    static String hash(byte[] bytes) throws Exception { return HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
    static byte[] manifest(String line) throws Exception { return (hash(line.getBytes(US_ASCII))+"\n"+line+"\n").getBytes(US_ASCII); }
    static String prefix(int version) { return "tsuretrogen/lazy-overworld/v"+version+" "+ID+" "+INDEX+" "+POLICY+" 3 32"; }
    static String suffix(int version,int mask) {
        String claims=" ignoreClaims="+((mask&1)!=0);
        return version==1?"":version==2?claims:claims+" ignoreStructures="+((mask&2)!=0)+" ignoreWaystones="+((mask&4)!=0)+(version==4?" debug="+((mask&8)!=0):"");
    }
    static String seed(int v,int mask) throws Exception { return hash((prefix(v)+suffix(v,mask)).getBytes(US_ASCII)); }
    static byte[] frame(long chunk,int blocks) { return ByteBuffer.allocate(12).putLong(chunk).putInt(blocks).array(); }
    static String next(String head,byte[] frame) throws Exception { return hash(ByteBuffer.allocate(44).put(HEX.parseHex(head)).put(frame).array()); }
    static Path progress(Path dir) { return dir.resolve("lazy-"+ID+".progress.v1"); }
    static SiteMode sites(int mask) { return new SiteMode((mask&1)!=0,(mask&2)!=0,(mask&4)!=0); }

    // For every supported other version/mode, repair the outer checksum but not the chain.
    // Both active-job verification and restart recovery must refuse, even with an empty log.
    static void tampering(Path dir, LazyStore s, LazyStore.Meta m,int version,int mask,String state) throws Exception {
        Path file=dir.resolve("lazy-job.v1"), log=progress(dir);
        var original=Files.readAllBytes(file); var bytes=Files.readAllBytes(log);
        for(int v=1;v<=4;v++) for(int other=0;other<(v==1?1:v==2?2:v==3?8:16);other++) {
            if(v==version && other==mask) continue;
            var modified=manifest(prefix(v)+state+suffix(v,other)); Files.write(file,modified);
            refused(()->s.verify(m)); var restart=new LazyStore(dir); refused(()->restart.recover(restart.read(),k->true));
            check(Arrays.equals(modified,Files.readAllBytes(file)) && Arrays.equals(bytes,Files.readAllBytes(log)));
        }
        String line=prefix(version)+state+suffix(version,mask);
        for(String malformed:List.of(line+" ignoreClaims=true",line+" ignoreStructures=true",line+" forceExisting=true",line+" debug=true",prefix(4)+state+suffix(3,mask)+" debug=0",prefix(4)+state+suffix(3,mask),
                prefix(3)+state+" ignoreStructures=true ignoreWaystones=false ignoreClaims=false",
                prefix(3)+state+" ignoreClaims=TRUE ignoreStructures=false ignoreWaystones=false",
                prefix(3)+state+" ignoreClaims=true ignoreStructures=false ignoreStructures=true",
                prefix(2)+state+" ignoreStructures=true",prefix(2)+state+" ignoreClaims=TRUE",prefix(3)+state)) {
            Files.write(file,manifest(malformed)); refused(s::read);
        }
        var bad=original.clone(); bad[0]^=1; Files.write(file,bad); refused(s::read);
        Files.write(file,original); s.verify(m);
    }

    static void fixture(Path dir,int version,int mask) throws Exception {
        Path file=dir.resolve("lazy-job.v1"), log=progress(dir);
        var s=new LazyStore(dir); LazyStore.Meta m; var approved=sites(mask);
        var first=frame(77,14); String start=seed(version,mask), head=next(start,first);
        String one=" paused 1 14 "+head;
        byte[] paused=manifest(prefix(version)+one+suffix(version,mask));
        boolean debug=(mask&8)!=0;
        if(version<4) {
            // Historical nonempty progress is independently encoded, not merely retagged.
            Files.write(file,paused); Files.write(log,first);
        } else {
            m=s.create(ID,INDEX,POLICY,3,32,approved,debug);
            check(s.read().equals(m) && m.sites().equals(approved) && m.head().equals(start)); s.verify(m);
            tampering(dir,s,m,version,mask," active 0 0 "+start);
            m=s.append(m,77,14).mode(false); s.save(m);
        }
        s=new LazyStore(dir); m=s.read(); check(m.debug()==debug && m.describe().contains("debug="+debug) && m.sites().equals(approved) && !m.active() && m.done()==1);
        check(s.recover(m,k->k==77).contains(77)); s.verify(m);
        check(Arrays.equals(paused,Files.readAllBytes(file)) && Arrays.equals(first,Files.readAllBytes(log)));
        tampering(dir,s,m,version,mask,one);
        m=m.mode(true); s.save(m); s.verify(m);
        var second=frame(88,0); head=next(head,second); m=s.append(m,88,0);
        check(m.sites().equals(approved) && m.blocks()==14 && m.done()==2 && m.head().equals(head));
        check(Arrays.equals(manifest(prefix(version)+" active 2 14 "+head+suffix(version,mask)),Files.readAllBytes(file)));
        check(Arrays.equals(ByteBuffer.allocate(24).put(first).put(second).array(),Files.readAllBytes(log)));
        var restart=new LazyStore(dir); var again=restart.read(); check(restart.recover(again,k->k==77 || k==88).size()==2);
        refused(()->restart.recover(again,k->k==77)); refused(()->restart.append(again,99,33));
        var end=restart.append(again,99,2); head=next(head,frame(99,2));
        check(end.debug()==debug && end.sites().equals(approved) && !end.active() && end.blocks()==16 && end.done()==3);
        check(Arrays.equals(manifest(prefix(version)+" paused 3 16 "+head+suffix(version,mask)),Files.readAllBytes(file)));
        check(restart.recover(end,k->true).size()==3);
        byte[] corrupt=Files.readAllBytes(log); corrupt[7]^=1; Files.write(log,corrupt); refused(()->restart.recover(end,k->true));
    }
    static void area(Path dir) throws Exception {
        var b=new AreaScope.Radius(-1,16,1); // chunk (-1,1), rectangle [-2..0] x [0..2]
        check(AreaScope.at(-17,-16).equals(new net.minecraft.world.level.ChunkPos(-2,-1)));
        check(b.describe().contains("chunkBounds=[-2,0..0,2] blockBounds=[-32,0..15,47]"));
        int[] calls={0,0,0};
        var scan=AreaScope.freeze(b,p->{calls[0]++;return p.x!=0;},p->{calls[1]++;return p.z!=1;},p->{calls[2]++;if(p.x==-2 && p.z==2) throw new IOException("claim");});
        var a=scan.scope(); check(Arrays.equals(calls,new int[]{9,6,4}) && scan.full()==6 && scan.reviewedFull()==4 && a.size()==3 && scan.firstRefusal().equals("claim"));
        // Independently derive three packed coordinates and bit indices 0,1,7.
        Set<Long> expected=Set.of(0xfffffffeL,0xffffffffL,0x2ffffffffL);
        String token="area=-1,16,1,83"; check(a.token().equals(token) && AreaScope.parse(token).equals(a));
        for(int x=-3;x<=1;x++) for(int z=-1;z<=3;z++) {
            var pos=new net.minecraft.world.level.ChunkPos(x,z); check(a.contains(pos)==expected.contains(pos.toLong()));
        }
        for(String bad:List.of("area=-1,16,1,283","area=-1,16,1,083","area=-1,16,1,0","area=-1,16,1,-1","area=-1,16,9,1","area=29999999,16,1,3","area=0,-29999999,0,1","area=-1,16,1,3,0")) refused(()->AreaScope.parse(bad));
        var s=new LazyStore(dir); var m=s.createArea(ID,a,73,POLICY,32,sites(5),true);
        String digest=hash(("resident-full/minecraft:overworld/v1 73 "+token).getBytes(US_ASCII));
        String pre="tsuretrogen/lazy-overworld/v5 "+ID+" "+digest+" "+POLICY+" 3 32", suffix=suffix(4,13)+" "+token;
        String head=hash((pre+suffix).getBytes(US_ASCII));
        check(m.area().equals(a) && m.head().equals(head) && m.index().equals(digest) && !m.index().equals(a.digest(74)));
        Path file=dir.resolve("lazy-job.v1"); check(Arrays.equals(manifest(pre+" active 0 0 "+head+suffix),Files.readAllBytes(file)));
        var partial=s.append(m,0xffffffffL,2).mode(false); s.save(partial);
        String one=pre+" paused 1 2 "+next(head,frame(0xffffffffL,2))+suffix;
        check(Arrays.equals(manifest(one),Files.readAllBytes(file)));
        var restart=new LazyStore(dir); var saved=restart.read(); check(saved.area().equals(a) && saved.sites().equals(sites(5)) && saved.debug());
        check(restart.recover(saved,k->true).contains(0xffffffffL));
        // A same-size approval with one different member and repaired outer checksum cannot be resumed.
        Files.write(file,manifest(one.replace(token,"area=-1,16,1,43"))); refused(()->restart.recover(restart.read(),k->true)); // completed bit 1 still present
        Files.write(file,manifest(one.replace("/v5 ","/v4 ").replace(" "+token,""))); refused(()->restart.recover(restart.read(),k->true));
        Files.write(file,manifest(one.replace(token,"area=-1,16,1,87"))); refused(restart::read);
        Files.write(file,manifest(one)); var running=saved.mode(true); restart.save(running);
        refused(()->restart.append(running,0,1)); check(Files.size(progress(dir))==12);
        var next=restart.append(running,0xfffffffeL,3); var end=restart.append(next,0x2ffffffffL,0);
        check(end.done()==3 && end.blocks()==5 && !end.active() && restart.recover(end,k->true).size()==3);
        // Even a self-consistent log/manifest pair cannot claim progress for a nonmember.
        var outside=frame(0,2); Files.write(progress(dir),outside);
        Files.write(file,manifest(pre+" paused 1 2 "+next(head,outside)+suffix)); refused(()->restart.recover(restart.read(),k->true));
        System.out.println("OK: bounded geometry, negative blocks, area live refusals; exact v5 scope bytes/chain, seed binding, restart, nonmember and widening/tamper refusals");
    }

    static void corners(Path dir) throws Exception {
        // Mixed axis order as well as reversed diagonal, ending just inside negative chunks.
        var b=new AreaScope.Corners(-1,-33,-17,1);
        check(b.equals(new AreaScope.Corners(-1,1,-17,-33)) && b.equals(new AreaScope.Corners(-17,-33,-1,1)));
        check(b.describe().equals("blockCorners=[-17,-33..-1,1] chunkBounds=[-2,-3..-1,0] blockBounds=[-32,-48..-1,15]"));
        check(new AreaScope.Corners(-1,-1,255,255).count()==289 && new AreaScope.Corners(-16,-16,-1,-1).count()==1);
        // Independent row-major indices 0,2,7 on a 2x4 rectangle; includes a member below row 2.
        var members=Set.of(new net.minecraft.world.level.ChunkPos(-2,-3),new net.minecraft.world.level.ChunkPos(-2,-2),new net.minecraft.world.level.ChunkPos(-1,0));
        var scan=AreaScope.freeze(b,members::contains,p->true,p->{}); var a=scan.scope();
        String token="corners=-17,-33,-1,1,85";
        check(scan.full()==3 && a.token().equals(token) && AreaScope.parse(token).equals(a));
        for(int x=-3;x<=0;x++) for(int z=-4;z<=1;z++) {
            var pos=new net.minecraft.world.level.ChunkPos(x,z); check(a.contains(pos)==members.contains(pos));
        }
        for(String bad:List.of("corners=-1,-33,-17,1,85","corners=-17,-33,-1,1,185","corners=-17,-33,-1,1,085",
                "corners=-17,-33,-1,1,0","corners=-1,0,256,0,1","corners=0,-1,0,256,1","corners=0,0,0,30000000,1","corners=0,0,0,1")) refused(()->AreaScope.parse(bad));
        var s=new LazyStore(dir); var m=s.createArea(ID,a,73,POLICY,32,sites(0),false);
        String digest=hash(("resident-full/minecraft:overworld/v1 73 "+token).getBytes(US_ASCII));
        String pre="tsuretrogen/lazy-overworld/v5 "+ID+" "+digest+" "+POLICY+" 3 32", suffix=suffix(4,0)+" "+token;
        long key=0xffffffffL; // (-1,0), bit 7
        String head=next(hash((pre+suffix).getBytes(US_ASCII)),frame(key,0)),line=pre+" paused 1 0 "+head+suffix;
        s.save(s.append(m,key,0).mode(false)); Path file=dir.resolve("lazy-job.v1");
        check(Arrays.equals(Files.readAllBytes(file),manifest(line)));
        var restart=new LazyStore(dir); var saved=restart.read(); check(saved.area().equals(a) && restart.recover(saved,k->true).contains(key));
        for(String changed:List.of("corners=-17,-33,-1,1,83","corners=-18,-33,-1,1,85")) {
            Files.write(file,manifest(line.replace(token,changed))); refused(()->restart.recover(restart.read(),k->true));
        }
        System.out.println("OK: inclusive two-corner rectangles, per-axis cap, canonical bytes and frozen membership after restart, repaired-checksum tamper refusals");
    }

    static void dimension(Path dir) throws Exception {
        String target="qa:deep/lab", sibling="qa:deep";
        var s=new LazyStore(dir,target);
        var a=new AreaScope(new AreaScope.Radius(0,0,0),java.math.BigInteger.ONE);
        var m=s.createArea(ID,a,73,POLICY,32,sites(0),true);
        String digest=hash(("resident-full/v2 "+target+" 73 area=0,0,0,1").getBytes(US_ASCII));
        String key=hash(target.getBytes(US_ASCII));
        check(!DimensionScope.relative(target).equals(DimensionScope.relative(sibling).resolve("lab")));
        check(m.index().equals(digest) && !digest.equals(a.digest(73,sibling)) && !digest.equals(a.digest(73)));
        String pre="tsuretrogen/lazy-dimension/v6 "+ID+" "+digest+" "+POLICY+" 1 32";
        String suffix=" ignoreClaims=false ignoreStructures=false ignoreWaystones=false debug=true dimension="+key+" area=0,0,0,1";
        String head=next(hash((pre+suffix).getBytes(US_ASCII)),frame(0,1));
        Path file=dir.resolve("lazy-job.v1"); var saved=s.append(m,0,1);
        check(Arrays.equals(Files.readAllBytes(file),manifest(pre+" paused 1 1 "+head+suffix)));
        var restarted=new LazyStore(dir,target);
        check(restarted.read().equals(saved) && restarted.recover(restarted.read(),k->true).contains(0));
        refused(()->new LazyStore(dir,sibling).read()); refused(()->new LazyStore(dir).read());
        Files.write(file,manifest((pre+" paused 1 1 "+head+suffix).replace(key,hash(sibling.getBytes(US_ASCII)))));
        var wrong=new LazyStore(dir,sibling);
        refused(()->wrong.recover(wrong.read(),k->true));
        System.out.println("OK: v6 dimension binding and preserved chain; same coordinates cannot transplant progress");
    }

    public static void main(String[] args) throws Exception {
        Path tmp=Files.createTempDirectory("lazy-store-offline-");
        try {
            area(Files.createDirectory(tmp.resolve("area"))); corners(Files.createDirectory(tmp.resolve("corners")));
            dimension(Files.createDirectory(tmp.resolve("dimension")));
            var seeds=new HashSet<String>();
            for(int v=1;v<=4;v++) for(int mask=0;mask<(v==1?1:v==2?2:v==3?8:16);mask++) {
                check(seeds.add(seed(v,mask))); fixture(Files.createDirectory(tmp.resolve(v+"-"+mask)),v,mask);
            }
            System.out.println("OK: all 11 v1-v3 nonempty legacy chains remain debug-off, all 16 v4 site/debug combinations, exact recovery/append/completion bytes, repaired-checksum tamper refusals");
        } finally { try(var paths=Files.walk(tmp)) { for(var path:paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path); } }
    }
}
