package com.phototime.restorer;

import android.system.Os;
import android.system.OsConstants;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.*;

/** Fixed-size, in-place JPEG metadata patch. No image re-encoding or relocation. */
final class JpegDates {
    private static final int LIMIT=64*1024*1024;
    static byte[] digest(InputStream stream)throws Exception{
        if(stream==null)throw new IOException("파일 읽기 실패");
        MessageDigest d=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];int n;long total=0;
        while((n=stream.read(b))!=-1){total+=n;if(total>LIMIT)throw new IOException("64MB보다 큰 파일은 지원하지 않습니다.");d.update(b,0,n);}return d.digest();
    }
    private static byte[] sha(byte[] b)throws Exception{return MessageDigest.getInstance("SHA-256").digest(b);}
    static final class Patch {
        final int pos;final byte[] before,after;
        Patch(byte[] b,int p,String s){pos=p;after=s.getBytes(StandardCharsets.US_ASCII);before=Arrays.copyOfRange(b,p,p+after.length);}
    }
    static void write(FileDescriptor fd,byte[] expected,LocalDateTime old,LocalDateTime target)throws Exception{
        android.system.StructStat stat=Os.fstat(fd);
        if(!OsConstants.S_ISREG(stat.st_mode)||stat.st_size<4||stat.st_size>LIMIT)throw new IOException("일반 JPEG 파일(64MB 이하)만 지원합니다.");
        byte[] original=new byte[(int)stat.st_size];readFully(fd,original,0);
        if(!MessageDigest.isEqual(sha(original),expected))throw new IOException("선택한 파일이 확인한 원본과 다릅니다.");
        List<Patch> patches=plan(original,old,target);
        // Verify every planned range is non-overlapping and currently unchanged.
        patches.sort(Comparator.comparingInt(p->p.pos));int end=0;
        for(Patch p:patches){if(p.pos<end||p.pos+p.after.length>original.length)throw new IOException("중복 또는 잘못된 메타데이터 위치");end=p.pos+p.after.length;}
        if(!MessageDigest.isEqual(hashFd(fd,original.length),expected))throw new IOException("파일이 변경되었습니다.");
        ArrayList<Patch> attempted=new ArrayList<>();
        try{
            for(Patch p:patches){attempted.add(p);writeFully(fd,p.after,p.pos);System.arraycopy(p.after,0,original,p.pos,p.after.length);}
            Os.fsync(fd);
            if(!MessageDigest.isEqual(hashFd(fd,original.length),sha(original)))throw new IOException("저장 검증 실패");
        }catch(Exception e){
            try{for(Patch p:attempted)writeFully(fd,p.before,p.pos);Os.fsync(fd);
                if(!MessageDigest.isEqual(hashFd(fd,original.length),expected))throw new IOException("원복 검증 실패");
            }catch(Exception rollback){throw new IOException("저장 및 원복 검증 실패. 별도 백업에서 원본을 복원하세요.",rollback);}
            throw new IOException("저장 실패: 원본 바이트를 복원했습니다.",e);
        }
    }
    private static byte[] hashFd(FileDescriptor fd,int size)throws Exception{
        if(Os.fstat(fd).st_size!=size)throw new IOException("파일 크기가 달라졌습니다.");
        MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] buf=new byte[65536];int off=0;
        while(off<size){int n=Os.pread(fd,buf,0,Math.min(buf.length,size-off),off);if(n<=0)throw new EOFException();md.update(buf,0,n);off+=n;}return md.digest();
    }
    private static void readFully(FileDescriptor fd,byte[] b,long off)throws Exception{int pos=0;while(pos<b.length){int n=Os.pread(fd,b,pos,b.length-pos,off+pos);if(n<=0)throw new EOFException();pos+=n;}}
    private static void writeFully(FileDescriptor fd,byte[] b,long off)throws Exception{int pos=0;while(pos<b.length){int n=Os.pwrite(fd,b,pos,b.length-pos,off+pos);if(n<=0)throw new IOException("쓰기 실패");pos+=n;}}
    static List<Patch> plan(byte[] b,LocalDateTime old,LocalDateTime target)throws IOException{
        if(b.length<4||u(b,0)!=255||u(b,1)!=216)throw new IOException("JPEG만 변경할 수 있습니다.");
        List<Patch> out=new ArrayList<>();int p=2,exifCount=0;boolean found=false;
        String before=TimeMath.EXIF.format(old),after=TimeMath.EXIF.format(target);
        while(p<b.length){
            if(u(b,p++)!=255)throw new IOException("잘못된 JPEG 마커");
            while(p<b.length&&u(b,p)==255)p++;
            if(p>=b.length)throw new IOException("잘못된 JPEG 마커");
            int marker=u(b,p++);if(marker==218||marker==217)break;
            if(marker==1||(marker>=208&&marker<=215))continue;
            if(p+2>b.length)throw new IOException("잘못된 JPEG 길이");int len=(u(b,p)<<8)|u(b,p+1);
            int start=p+2,end=p+len;if(len<2||end>b.length)throw new IOException("잘못된 JPEG 길이");
            if(marker==225&&prefix(b,start,end,"Exif\0\0")){
                if(++exifCount>1)throw new IOException("여러 EXIF 영역은 안전하게 변경할 수 없습니다.");
                Tiff t=new Tiff(b,start+6,end);Map<Integer,Entry> ifd=t.ifd(t.num(t.base+4,4));
                Entry pointer=ifd.get(0x8769);if(pointer==null||pointer.type!=4||pointer.count!=1)throw new IOException("EXIF IFD가 없습니다.");
                Map<Integer,Entry> sub=t.ifd(t.num(pointer.at,4));
                Entry capture=sub.get(0x9003);
                if(capture==null||!before.equals(t.date(capture)))throw new IOException("기록된 촬영 시각이 확인한 값과 다릅니다.");
                Entry frac=sub.get(0x9291);
                String existing=t.fraction(frac);
                if(!TimeMath.exif(before,existing).equals(old))throw new IOException("촬영 시각의 소수초가 다릅니다.");
                out.add(new Patch(b,capture.at,after));t.patchFraction(frac,target,out);
                t.related(ifd.get(0x0132),sub.get(0x9290),before,after,existing,target,out);
                t.related(sub.get(0x9004),sub.get(0x9292),before,after,existing,target,out);
                found=true;
            }else if(marker==225&&prefix(b,start,end,"http://ns.adobe.com/xap/1.0/\0")){
                // Standard XMP capture fields only; preserve packet length and timezone suffix.
                String xml=new String(b,start,end-start,StandardCharsets.ISO_8859_1);
                String iso=before.substring(0,10).replace(':','-')+"T"+before.substring(11);
                String next=after.substring(0,10).replace(':','-')+"T"+after.substring(11);
                Pattern pat=Pattern.compile("(?:\\b(?:exif:DateTimeOriginal|exif:DateTimeDigitized|xmp:CreateDate|photoshop:DateCreated|tiff:DateTime)\\s*=\\s*[\"']|<(?:exif:DateTimeOriginal|exif:DateTimeDigitized|xmp:CreateDate|photoshop:DateCreated|tiff:DateTime)\\s*>)("+Pattern.quote(iso)+")(?:\\.([0-9]+))?");
                Matcher m=pat.matcher(xml);while(m.find()){out.add(new Patch(b,start+m.start(1),next));if(m.group(2)!=null){int n=m.group(2).length();out.add(new Patch(b,start+m.start(2),fraction(target,n)));}}
            }else if(marker==225&&prefix(b,start,end,"http://ns.adobe.com/xmp/extension/\0"))throw new IOException("확장 XMP가 있는 JPEG는 안전을 위해 변경하지 않습니다.");
            p=end;
        }
        if(!found)throw new IOException("변경 가능한 DateTimeOriginal이 없습니다.");
        return out;
    }
    private static int u(byte[] b,int p){return b[p]&255;}
    private static boolean prefix(byte[] b,int p,int end,String s){byte[] a=s.getBytes(StandardCharsets.US_ASCII);if(p+a.length>end)return false;for(int i=0;i<a.length;i++)if(b[p+i]!=a[i])return false;return true;}
    private static String fraction(LocalDateTime t,int n){String v=String.format(Locale.ROOT,"%09d",t.getNano());return n<=9?v.substring(0,n):v+String.format(Locale.ROOT,"%0"+(n-9)+"d",0);}
    static final class Entry{int type,at;long count;Entry(int t,long c,int a){type=t;count=c;at=a;}}
    static final class Tiff {
        final byte[] b;final int base,end;final boolean le;
        Tiff(byte[] a,int s,int e)throws IOException{b=a;base=s;end=e;check(s,8);le=b[s]=='I'&&b[s+1]=='I';if(!le&&!(b[s]=='M'&&b[s+1]=='M'))throw new IOException("TIFF byte order");if(num(s+2,2)!=42)throw new IOException("TIFF header");}
        void check(long p,long n)throws IOException{if(p<base||n<0||p+n>end)throw new IOException("EXIF 범위 오류");}
        long num(int p,int n)throws IOException{check(p,n);long v=0;for(int i=0;i<n;i++)v=(v<<8)|u(b,p+(le?n-1-i:i));return v;}
        int offset(long p)throws IOException{long a=base+p;check(a,0);return (int)a;}
        Map<Integer,Entry> ifd(long off)throws IOException{
            int p=offset(off);int count=(int)num(p,2);check(p+2,(long)count*12+4);Map<Integer,Entry> entries=new HashMap<>();
            for(int i=0;i<count;i++){int q=p+2+i*12,tag=(int)num(q,2),type=(int)num(q+2,2);long n=num(q+4,4);
                if(tag!=0x8769&&tag!=0x0132&&tag!=0x9003&&tag!=0x9004&&tag!=0x9290&&tag!=0x9291&&tag!=0x9292)continue;
                if(entries.containsKey(tag))throw new IOException("중복 EXIF 태그");
                if(type!=2&&type!=4)throw new IOException("지원하지 않는 EXIF 태그 형식");
                long size=n*(type==4?4:1);int at=size<=4?q+8:offset(num(q+8,4));check(at,size);entries.put(tag,new Entry(type,n,at));
            }return entries;
        }
        String date(Entry e)throws IOException{if(e==null)return null;if(e.type!=2||e.count!=20||b[e.at+19]!=0)throw new IOException("표준 날짜 형식이 아닙니다.");return new String(b,e.at,19,StandardCharsets.US_ASCII);}
        String fraction(Entry e)throws IOException{if(e==null)return null;if(e.type!=2||e.count<2||e.count>32||b[e.at+(int)e.count-1]!=0)throw new IOException("소수초 형식 오류");String s=new String(b,e.at,(int)e.count-1,StandardCharsets.US_ASCII);if(!s.matches("[0-9]+"))throw new IOException("소수초 형식 오류");return s;}
        void patchFraction(Entry e,LocalDateTime t,List<Patch> out)throws IOException{String s=fraction(e);if(s!=null)out.add(new Patch(b,e.at,JpegDates.fraction(t,s.length())));}
        void related(Entry e,Entry frac,String before,String after,String originalFraction,LocalDateTime target,List<Patch> out)throws IOException{
            if(e==null||!before.equals(date(e)))return;
            String s=fraction(frac);if(s!=null&&!Objects.equals(s,originalFraction))return;
            out.add(new Patch(b,e.at,after));patchFraction(frac,target,out);
        }
    }
}
