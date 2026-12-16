package com.phototime.restorer;
import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private static final int PICK=7, EDIT_PICK=8, EDIT_PERMISSION=9, INK=0xff172b35, TEAL=0xff155e75;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ArrayList<Photo> photos=new ArrayList<>();
    private final ArrayList<Profile> profiles=new ArrayList<>();
    private LinearLayout page;
    private boolean loading=false;
    private int request=0;
    private static final DateTimeFormatter DISPLAY=DateTimeFormatter.ofPattern("uuuu-MM-dd (EEE) HH:mm:ss", Locale.KOREAN);
    static class Photo { String name,model,error; LocalDateTime time; Uri uri; boolean saved; }
    private Photo pendingPhoto;
    private LocalDateTime pendingTime;
    private byte[] pendingHash;
    static class Profile {
        String name,model; LocalDate from,to; long ms;
        Profile(String n,String m,LocalDate f,LocalDate t,long v){name=n;model=m;from=f;to=t;ms=v;}
        JSONObject json() throws JSONException {return new JSONObject().put("name",name).put("model",model).put("from",from.toString()).put("to",to.toString()).put("ms",ms);}
    }
    @Override public void onCreate(Bundle b){super.onCreate(b);loadProfiles();render();accept(getIntent());}
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
    private void loadProfiles(){
        String saved=getPreferences(MODE_PRIVATE).getString("profiles","[]");
        try{JSONArray a=new JSONArray(saved);for(int i=0;i<a.length();i++){JSONObject j=a.getJSONObject(i);profiles.add(new Profile(j.getString("name"),j.getString("model"),LocalDate.parse(j.getString("from")),LocalDate.parse(j.getString("to")),j.getLong("ms")));}}catch(Exception e){toast("저장된 프로필을 읽지 못했습니다.");}
    }
    private void save(){try{JSONArray a=new JSONArray();for(Profile p:profiles)a.put(p.json());getPreferences(MODE_PRIVATE).edit().putString("profiles",a.toString()).apply();}catch(JSONException e){throw new IllegalStateException(e);}}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView text(LinearLayout parent,String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(null,Typeface.BOLD);t.setPadding(0,dp(5),0,dp(5));parent.addView(t);return t;}
    private void button(LinearLayout parent,String s,Runnable task){Button b=new Button(this);b.setText(s);b.setAllCaps(false);parent.addView(b);b.setOnClickListener(v->task.run());}
    private void line(){View v=new View(this);v.setBackgroundColor(0xffd5e0e4);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.setMargins(0,dp(14),0,dp(14));page.addView(v,lp);}
    private void render(){
        ScrollView scroll=new ScrollView(this);page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(20),dp(24),dp(20),dp(24));page.setBackgroundColor(Color.WHITE);scroll.addView(page);setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{v.setPadding(0,insets.getSystemWindowInsetTop(),0,insets.getSystemWindowInsetBottom());return insets;});scroll.requestApplyInsets();
        text(page,"촬영시간 복원",26,INK,true);text(page,"EXIF 날짜 보정 · 스마트폰 내부에서만 처리",14,TEAL,false);
        button(page,"기기에서 사진 선택",()->{if(loading)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("image/*");i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);i.putExtra(Intent.EXTRA_LOCAL_ONLY,true);i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);startActivityForResult(i,PICK);});
        button(page,"보정 프로필 관리",()->{if(!loading)manage();});
        if(loading)text(page,"메타데이터 읽는 중…",16,INK,false);
        else if(photos.isEmpty())text(page,"갤러리에서 사진 공유 → 촬영시간 복원\n또는 위의 사진 선택 버튼을 이용하세요.\n처음에는 기준 사진으로 새 보정 프로필을 만드세요.",16,INK,false);
        for(Photo p:photos){line();showPhoto(p);}
        line();text(page,"앱에 인터넷 권한 없음 · 확인한 경우에만 JPEG 날짜 변경\n원본 파일은 미리 별도 백업하세요. 제조사 전용 날짜는 보존됩니다.\n복원 시각은 카메라 시간 오차가 일정하다는 가정에 따른 추정값입니다.",12,0xff52636b,false);
    }
    private void showPhoto(Photo p){
        text(page,p.name,16,INK,true);if(p.error!=null){text(page,p.error,15,0xffa02727,false);return;}
        text(page,"카메라: "+(p.model==null?"확인 불가":p.model),14,INK,false);text(page,"기록 시각 (DateTimeOriginal)",13,INK,false);text(page,DISPLAY.format(p.time),18,INK,true);
        if(p.saved){text(page,"촬영일시 저장 완료",18,TEAL,true);return;}
        ArrayList<Profile> matches=new ArrayList<>();for(Profile q:profiles)if(TimeMath.matches(p.model,q.model,p.time,q.from,q.to))matches.add(q);
        if(matches.size()==1)showCorrection(p,matches.get(0));
        else {text(page,matches.isEmpty()?"자동 적용할 프로필이 없습니다.":"여러 프로필이 일치합니다. 직접 선택하세요.",14,0xffa05a00,true);if(!profiles.isEmpty())button(page,"프로필 직접 선택",()->choose(p));}
        button(page,"촬영일시 직접 지정",()->confirmEdit(p,p.time));
        button(page,"이 사진을 기준으로 새 프로필",()->edit(-1,p));
    }
    private void showCorrection(Photo p,Profile q){String result=DISPLAY.format(TimeMath.correct(p.time,q.ms));text(page,"실제 촬영 일시 (추정)",14,TEAL,true);text(page,result,24,TEAL,true);text(page,q.name+" · "+formatOffset(q.ms),13,INK,false);button(page,"복원 시각 복사",()->copy(result));button(page,"촬영일시 변경",()->confirmEdit(p,TimeMath.correct(p.time,q.ms)));}
    private void choose(Photo p){String[] names=profiles.stream().map(q->q.name+" / "+q.model).toArray(String[]::new);new AlertDialog.Builder(this).setTitle("수동 보정 (범위·모델 무시)").setItems(names,(d,w)->{Profile q=profiles.get(w);String result=DISPLAY.format(TimeMath.correct(p.time,q.ms));new AlertDialog.Builder(this).setTitle("수동 보정 결과 (추정)").setMessage(result+"\n"+q.name).setPositiveButton("변경 검토",(a,b)->confirmEdit(p,TimeMath.correct(p.time,q.ms))).setNeutralButton("복사",(a,b)->copy(result)).setNegativeButton("닫기",null).show();}).show();}
    private void copy(String s){((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("촬영시간 추정",s));toast("복사했습니다.");}
    private String formatOffset(long ms){Duration d=Duration.ofMillis(Math.abs(ms));return (ms<0?"−":"+")+d.toDays()+"일 "+((d.getSeconds()/3600)%24)+"시간 "+((d.getSeconds()/60)%60)+"분 "+(d.getSeconds()%60)+"초";}
    private void manage(){String[] names=new String[profiles.size()+1];for(int i=0;i<profiles.size();i++){Profile p=profiles.get(i);names[i]=p.name+"\n"+formatOffset(p.ms);}names[names.length-1]="+ 새 프로필";new AlertDialog.Builder(this).setTitle("보정 프로필").setItems(names,(d,w)->edit(w==profiles.size()?-1:w,null)).setNegativeButton("닫기",null).show();}
    private EditText field(LinearLayout l,String label,String value){text(l,label,13,INK,false);EditText e=new EditText(this);e.setSingleLine(true);e.setText(value);l.addView(e);return e;}
    private void edit(int index,Photo photo){
        Profile old=index<0?null:profiles.get(index);LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(20),dp(8),dp(20),dp(8));ScrollView sc=new ScrollView(this);sc.addView(form);
        String day=photo==null?"":photo.time.toLocalDate().toString(), camera=photo==null||photo.model==null?"":photo.model;
        EditText name=field(form,"프로필 이름",old==null?camera:old.name),model=field(form,"EXIF 카메라 모델 (정확히 일치)",old==null?camera:old.model),from=field(form,"기록 날짜 시작 (YYYY-MM-DD)",old==null?day:old.from.toString()),to=field(form,"기록 날짜 끝 (YYYY-MM-DD)",old==null?day:old.to.toString());
        EditText off=field(form,"보정값 밀리초 (+ 실제가 더 늦음)",old==null?"":Long.toString(old.ms));
        text(form,"또는 기준 촬영 시각 두 개를 입력하여 보정값을 계산하세요. 두 값 모두 같은 현지 시간 기준입니다.",12,INK,false);
        String anchor=photo==null?"":TimeMath.INPUT.format(photo.time);
        EditText recorded=field(form,"기록 기준 (YYYY-MM-DD HH:mm:ss)",anchor),actual=field(form,"실제 기준 (YYYY-MM-DD HH:mm:ss)","");
        button(form,"기준 시각으로 보정값 계산",()->{try{LocalDateTime r=LocalDateTime.parse(recorded.getText().toString().trim(),TimeMath.INPUT);if(photo!=null&&recorded.getText().toString().trim().equals(anchor))r=photo.time;off.setText(Long.toString(TimeMath.offset(r,LocalDateTime.parse(actual.getText().toString().trim(),TimeMath.INPUT))));}catch(Exception e){toast("날짜와 시간 형식을 확인하세요.");}});
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(index<0?"새 프로필":"프로필 수정").setView(sc).setPositiveButton("저장",null).setNegativeButton("취소",null);
        if(old!=null)builder.setNeutralButton("삭제",(d,w)->new AlertDialog.Builder(this).setMessage("이 프로필을 삭제할까요?").setPositiveButton("삭제",(a,b)->{profiles.remove(index);save();render();}).setNegativeButton("취소",null).show());
        AlertDialog dialog=builder.create();dialog.setOnShowListener(x->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{String n=name.getText().toString().trim(),m=model.getText().toString().trim();LocalDate f=LocalDate.parse(from.getText().toString().trim()),t=LocalDate.parse(to.getText().toString().trim());long ms=Long.parseLong(off.getText().toString().trim());if(n.isEmpty()||m.isEmpty()||t.isBefore(f)||ms>3155760000000L||ms< -3155760000000L)throw new IllegalArgumentException();Profile q=new Profile(n,m,f,t,ms);if(index<0)profiles.add(q);else profiles.set(index,q);save();dialog.dismiss();render();}catch(Exception e){toast("입력값을 확인하고 보정값을 계산하세요.");}}));dialog.show();
    }
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(req==PICK&&result==RESULT_OK&&data!=null)accept(data);
        else if(req==EDIT_PERMISSION){if(result==RESULT_OK&&pendingPhoto!=null)writeDate(pendingPhoto.uri);else clearEdit();}
        else if(req==EDIT_PICK){if(result==RESULT_OK&&data!=null&&data.getData()!=null&&pendingPhoto!=null)writeDate(data.getData());else clearEdit();}}
    private void accept(Intent i){if(i==null)return;LinkedHashSet<Uri> uris=new LinkedHashSet<>();if(Intent.ACTION_SEND.equals(i.getAction())){Uri u=i.getParcelableExtra(Intent.EXTRA_STREAM);if(u!=null)uris.add(u);}else if(Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())){ArrayList<Uri> a=i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);if(a!=null)uris.addAll(a);}if(i.getClipData()!=null)for(int j=0;j<i.getClipData().getItemCount();j++){Uri u=i.getClipData().getItemAt(j).getUri();if(u!=null)uris.add(u);}if(i.getData()!=null)uris.add(i.getData());if(uris.isEmpty())return;
        int seq=++request;loading=true;photos.clear();render();worker.execute(()->{ArrayList<Photo> found=new ArrayList<>();for(Uri u:uris)found.add(read(u));runOnUiThread(()->{if(isDestroyed()||seq!=request)return;photos.clear();photos.addAll(found);loading=false;render();});});}
    private Photo read(Uri u){Photo p=new Photo();p.uri=u;p.name="선택한 사진";if(!"content".equals(u.getScheme())){p.error="지원하지 않는 파일 주소입니다.";return p;}
        try(android.database.Cursor c=getContentResolver().query(u,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())p.name=c.getString(0);}catch(Exception ignored){}
        try(InputStream in=getContentResolver().openInputStream(u)){if(in==null)throw new IOException();ExifInterface e=new ExifInterface(in);p.model=e.getAttribute(ExifInterface.TAG_MODEL);String original=e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL);String sub=e.getAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL);if(original==null){p.error="원본 촬영 시각(DateTimeOriginal)이 없습니다. 공유 시 메타데이터가 제거되었을 수 있습니다.";return p;}p.time=TimeMath.exif(original,sub);}catch(Exception e){p.error="EXIF를 읽지 못했거나 촬영 시각이 올바르지 않습니다.";}return p;
    }

    private void confirmEdit(Photo p,LocalDateTime suggested){
        if(loading||pendingPhoto!=null)return;
        LinearLayout f=new LinearLayout(this);f.setOrientation(LinearLayout.VERTICAL);f.setPadding(dp(20),dp(8),dp(20),dp(8));
        text(f,"변경 전: "+DISPLAY.format(p.time),15,INK,false);
        EditText value=field(f,"변경할 촬영 시각 (YYYY-MM-DD HH:mm:ss)",TimeMath.INPUT.format(suggested));
        text(f,"JPEG 원본의 날짜 필드만 변경합니다. 다른 촬영 데이터는 유지되지만 제조사 전용 날짜는 바뀌지 않습니다. 먼저 원본을 별도 백업하세요. 공유된 파일에 쓰기 권한이 없으면 같은 원본을 다시 선택해야 합니다.",13,INK,false);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("촬영일시 변경 검토").setView(f).setNegativeButton("취소",null).setPositiveButton("확인",null).create();
        d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{
            LocalDateTime target=LocalDateTime.parse(value.getText().toString().trim(),TimeMath.INPUT);
            if(target.getYear()<1900||target.getYear()>9999||target.equals(p.time))throw new IllegalArgumentException();
            d.dismiss();new AlertDialog.Builder(this).setTitle("원본 파일 변경").setMessage(p.name+"\n\n"+DISPLAY.format(p.time)+" → "+DISPLAY.format(target)+"\n\n이 사진의 메타데이터를 실제로 변경할까요?")
                .setNegativeButton("취소",null).setPositiveButton("변경",(a,b)->prepareEdit(p,target)).show();
        }catch(Exception e){toast("다른 올바른 날짜와 시간을 입력하세요.");}}));d.show();
    }
    private void prepareEdit(Photo p,LocalDateTime target){
        pendingPhoto=p;pendingTime=target;loading=true;render();
        worker.execute(()->{try{
            byte[] hash;try(InputStream in=getContentResolver().openInputStream(p.uri)){hash=JpegDates.digest(in);}
            runOnUiThread(()->{if(isDestroyed())return;pendingHash=hash;loading=false;render();requestEditPermission(p.uri);});
        }catch(Exception e){runOnUiThread(()->{clearEdit();toast("원본을 읽지 못했습니다. 기기에서 직접 선택하세요.");});}});
    }
    private boolean localUri(Uri u){
        String a=u.getAuthority();return "content".equals(u.getScheme())&&("media".equals(a)||"com.android.externalstorage.documents".equals(a)||"com.android.providers.media.documents".equals(a)||"com.android.providers.downloads.documents".equals(a));
    }
    private void requestEditPermission(Uri uri){
        if(localUri(uri)&&checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),Intent.FLAG_GRANT_WRITE_URI_PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED){writeDate(uri);return;}
        if(android.os.Build.VERSION.SDK_INT>=30&&"media".equals(uri.getAuthority())){
            try{PendingIntent p=android.provider.MediaStore.createWriteRequest(getContentResolver(),Collections.singletonList(uri));startIntentSenderForResult(p.getIntentSender(),EDIT_PERMISSION,null,0,0,0);return;}catch(Exception ignored){}
        }
        pickEdit();
    }
    private void pickEdit(){
        new AlertDialog.Builder(this).setTitle("원본 사진 다시 선택").setMessage("현재 공유 주소에 쓰기 권한이 없습니다. 내 파일에서 방금 확인한 동일한 JPEG 원본을 선택하세요. 파일 내용이 다르면 변경하지 않습니다. 클라우드 파일은 지원하지 않습니다.").setNegativeButton("취소",(d,w)->clearEdit()).setPositiveButton("선택",(d,w)->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("image/jpeg");i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_LOCAL_ONLY,true);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);startActivityForResult(i,EDIT_PICK);
        }).setOnCancelListener(d->clearEdit()).show();
    }
    private void clearEdit(){pendingPhoto=null;pendingTime=null;pendingHash=null;loading=false;if(!isDestroyed())render();}
    private void writeDate(Uri uri){
        if(!localUri(uri)){clearEdit();toast("기기에 저장된 JPEG만 변경할 수 있습니다.");return;}
        final Photo p=pendingPhoto;final LocalDateTime target=pendingTime;final byte[] hash=pendingHash;
        loading=true;render();
        worker.execute(()->{
            String error=null;boolean index=false;boolean success=false;
            try(android.os.ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(uri,"rw")){
                if(fd==null)throw new IOException("파일을 열지 못했습니다.");
                JpegDates.write(fd.getFileDescriptor(),hash,p.time,target);
                success=true;
            }catch(Exception e){error=e.getMessage()==null?"파일을 변경하지 못했습니다.":e.getMessage();}
            if(success&&"media".equals(uri.getAuthority())){
                try{
                    String tz=null;try(InputStream in=getContentResolver().openInputStream(uri)){tz=new ExifInterface(in).getAttribute("OffsetTimeOriginal");}
                    java.time.Instant t=tz==null?target.atZone(ZoneId.systemDefault()).toInstant():target.toInstant(ZoneOffset.of(tz));
                    ContentValues cv=new ContentValues();cv.put("datetaken",t.toEpochMilli());index=getContentResolver().update(uri,cv,null,null)>0;
                }catch(Exception ignored){}
            }
            final boolean ok=success, indexed=index;final String message=error;
            runOnUiThread(()->{if(isDestroyed())return;if(ok){p.time=target;p.saved=true;p.uri=uri;clearEdit();toast(indexed?"촬영일시 변경 및 갤러리 인덱스 갱신 완료":"촬영일시 변경 완료. 갤러리 표시 갱신에는 시간이 걸릴 수 있습니다.");}
                else {clearEdit();new AlertDialog.Builder(this).setTitle("변경하지 못했습니다").setMessage(message+"\n\n공유본과 원본이 다르거나 쓰기 권한이 없으면 앱에서 기기 원본을 직접 선택하세요.").setPositiveButton("닫기",null).show();}});
        });
    }
}
