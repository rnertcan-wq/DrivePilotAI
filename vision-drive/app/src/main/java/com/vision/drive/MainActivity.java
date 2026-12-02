package com.vision.drive;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.location.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.ContactsContract;
import android.speech.*;
import android.speech.tts.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.*;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import org.tensorflow.lite.support.image.TensorImage;
import org.tensorflow.lite.task.core.BaseOptions;
import org.tensorflow.lite.task.vision.detector.Detection;
import org.tensorflow.lite.task.vision.detector.ObjectDetector;

public class MainActivity extends Activity implements SurfaceHolder.Callback, LocationListener {
    private static final int BG=0xff101823, PANEL=0xff1b2939, TEXT=0xfff2f6fb, MUTED=0xffa6b9cb, CYAN=0xff65dce8, RED=0xffff7777;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService visionExecutor=Executors.newSingleThreadExecutor();
    private final AtomicBoolean frameBusy=new AtomicBoolean(false);
    private boolean resumed=false, voiceActive=false, recognizing=false, speaking=false;
    private boolean cameraWanted=false, analysing=false, ocrEnabled=true, recording=false;
    private int lens=Camera.CameraInfo.CAMERA_FACING_BACK, cameraId=-1, displayRotation=0;
    private Camera camera;
    private MediaRecorder recorder;
    private File currentVideo;
    private SurfaceView surface;
    private SurfaceHolder holder;
    private DetectionOverlay overlay;
    private TextView speedText, voiceStatus, cameraStatus, analysisStatus, clockText;
    private Button voiceButton, cameraButton, analysisButton, ocrButton, recordButton, gpsButton;
    private SpeechRecognizer speech;
    private TextToSpeech tts;
    private boolean ttsReady=false;
    private LocationManager locationManager;
    private float speedKmh=-1f, previousLeadHeight=-1f;
    private long lastLocationAt=0, lastFrameAt=0, lastOcrAt=0, lastLeadAt=0, lastWarningAt=0, lastSpokenSignAt=0;
    private int leadGrowthFrames=0;
    private String lastSpokenText="";
    private ObjectDetector detector;
    private TextRecognizer textRecognizer;
    private final Runnable clockTick=new Runnable(){public void run(){
        if(!resumed)return;
        clockText.setText(new SimpleDateFormat("HH:mm",Locale.getDefault()).format(new Date()));
        if(lastLocationAt==0 || SystemClock.elapsedRealtime()-lastLocationAt>12000){speedKmh=-1;speedText.setText("-- km/sa");}
        main.postDelayed(this,1000);
    }};
    private final Runnable restartListening=()->listenAgain();

    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private TextView text(String value,int size,int color){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);return t;
    }
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private GradientDrawable bg(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private Button button(String title,View.OnClickListener listener){
        Button b=new Button(this);b.setText(title);b.setTextColor(TEXT);b.setTextSize(13);b.setAllCaps(false);
        b.setMinHeight(dp(48));b.setPadding(dp(8),dp(3),dp(8),dp(3));b.setBackground(bg(PANEL,12));b.setOnClickListener(listener);return b;
    }
    private void add(LinearLayout parent,View child){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,dp(3),0,dp(3));parent.addView(child,p);
    }
    private void addPair(LinearLayout parent,Button a,Button b){
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(49),1);p.setMargins(0,dp(3),dp(3),dp(3));row.addView(a,p);
        LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(0,dp(49),1);q.setMargins(dp(3),dp(3),0,dp(3));row.addView(b,q);parent.addView(row);
    }

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        tts=new TextToSpeech(this,result->{
            if(result==TextToSpeech.SUCCESS){ttsReady=tts.setLanguage(new Locale("tr","TR"))>=TextToSpeech.LANG_AVAILABLE;}
        });
        try{
            detector=ObjectDetector.createFromFileAndOptions(this,"mobilenetv1.tflite",
                ObjectDetector.ObjectDetectorOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setNumThreads(2).build())
                    .setMaxResults(8).setScoreThreshold(0.48f).build());
        }catch(Exception e){analysisStatus.setText("Nesne modeli yüklenemedi: "+e.getClass().getSimpleName());}
        try{textRecognizer=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);}
        catch(Exception e){cameraStatus.setText("Tabela OCR motoru açılamadı.");}
    }

    private void buildUi(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.HORIZONTAL);
        root.setPadding(dp(12),dp(7),dp(12),dp(7));root.setBackgroundColor(BG);
        ScrollView scroll=new ScrollView(this);LinearLayout controls=column();controls.setPadding(0,0,dp(10),0);scroll.addView(controls);
        root.addView(scroll,new LinearLayout.LayoutParams(0,-1,0.40f));
        LinearLayout right=column();root.addView(right,new LinearLayout.LayoutParams(0,-1,0.60f));
        TextView brand=text("VISION  /  DRIVE",20,CYAN);brand.setTypeface(null,1);add(controls,brand);
        clockText=text("--:--",15,MUTED);add(controls,clockText);
        speedText=text("-- km/sa",34,TEXT);speedText.setTypeface(null,1);add(controls,speedText);
        add(controls,text("GPS tahmini • araç göstergesi değildir",11,MUTED));
        voiceStatus=text("Sesli asistan kapalı",14,CYAN);add(controls,voiceStatus);
        voiceButton=button("HEY VISION  •  dinlemeyi başlat",v->{if(voiceActive)stopVoice();else requestVoice();});add(controls,voiceButton);
        gpsButton=button("GPS hızını başlat",v->{if(locationManager==null)requestGps();else stopGps();});add(controls,gpsButton);
        addPair(controls,button("Haritalar",v->openMaps("")),button("Spotify",v->openParked("com.spotify.music")));
        addPair(controls,button("Müzik duraklat",v->media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)),button("Sonraki parça",v->media(KeyEvent.KEYCODE_MEDIA_NEXT)));
        add(controls,button("ChatGPT uygulamasını aç",v->openParked("com.openai.chatgpt")));
        add(controls,button("Kişiyi ara (sesli komut)",v->requestContacts()));
        add(controls,text("Hey Vision komutları: haritayı aç, navigasyon [yer], hızımı söyle, sonraki şarkı, müziği durdur, [kişi adı] ara, ChatGPT aç.",11,MUTED));
        TextView camTitle=text("YOL GÖRÜŞÜ",16,TEXT);camTitle.setTypeface(null,1);add(right,camTitle);
        FrameLayout frame=new FrameLayout(this);
        surface=new SurfaceView(this);holder=surface.getHolder();holder.addCallback(this);frame.addView(surface,new FrameLayout.LayoutParams(-1,-1));
        overlay=new DetectionOverlay(this);frame.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        right.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        cameraStatus=text("Kamera kapalı • kayıt yok",12,MUTED);add(right,cameraStatus);
        analysisStatus=text("Yapay zekâ analizi kapalı",12,CYAN);add(right,analysisStatus);
        cameraButton=button("Kamerayı aç (arka)",v->{if(cameraWanted)closeCamera();else requestCamera();});
        recordButton=button("Sessiz kaydı başlat",v->{if(recording)stopRecording(true);else startRecording();});
        addPair(right,cameraButton,recordButton);
        analysisButton=button("Yol analizini başlat",v->{analysing=!analysing;analysisButton.setText(analysing?"Yol analizini durdur":"Yol analizini başlat");analysisStatus.setText(analysing?"Araç / yaya / trafik ışığı / dur levhası aranıyor":"Yapay zekâ analizi kapalı");});
        ocrButton=button("Tabela yazısı: açık",v->{ocrEnabled=!ocrEnabled;ocrButton.setText("Tabela yazısı: "+(ocrEnabled?"açık":"kapalı"));});
        addPair(right,analysisButton,ocrButton);
        add(right,button("Ön / arka kamerayı değiştir",v->switchCamera()));
        add(right,text("Takip uyarısı deneysel görüntü yaklaşma analizidir; metre veya güvenli takip mesafesi ölçmez. Sürüş destek sistemi değildir.",11,MUTED));
        setContentView(root);
    }

    private boolean granted(String permission){return checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private void setVoiceStatus(String s){if(voiceStatus!=null)voiceStatus.setText(s);}
    private boolean likelyParked(){return speedKmh<0 || speedKmh<1.0f;}
    private void openParked(String pkg){
        if(!likelyParked()){toast("Bu işlem için aracı güvenli yere park et.");return;}
        new AlertDialog.Builder(this).setTitle("Güvenli duruş")
            .setMessage("Bu uygulamayı yalnızca araç park halindeyken aç.")
            .setNegativeButton("İptal",null).setPositiveButton("Park ettim",(d,w)->{
                Intent i=getPackageManager().getLaunchIntentForPackage(pkg);
                if(i!=null)startActivity(i);else toast("Uygulama yüklü değil.");
            }).show();
    }
    private void openMaps(String query){
        try{
            Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse(query==null||query.trim().isEmpty()?"geo:0,0":"google.navigation:q="+Uri.encode(query)));
            i.setPackage("com.google.android.apps.maps");
            if(i.resolveActivity(getPackageManager())==null)i.setPackage(null);
            startActivity(i);
        }catch(Exception e){toast("Haritalar açılamadı.");}
    }
    private void media(int key){
        AudioManager a=(AudioManager)getSystemService(AUDIO_SERVICE);
        a.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,key));
        a.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,key));
    }

    private void requestGps(){
        if(!granted(Manifest.permission.ACCESS_FINE_LOCATION)&&!granted(Manifest.permission.ACCESS_COARSE_LOCATION)){
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},10);return;
        }
        startGps();
    }
    private void startGps(){
        try{
            locationManager=(LocationManager)getSystemService(LOCATION_SERVICE);
            String provider=granted(Manifest.permission.ACCESS_FINE_LOCATION)&&locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)?LocationManager.GPS_PROVIDER:LocationManager.NETWORK_PROVIDER;
            if(!locationManager.isProviderEnabled(provider)){toast("Konum servisini aç.");locationManager=null;return;}
            locationManager.requestLocationUpdates(provider,1000,0,this);
            gpsButton.setText("GPS hızını durdur");
        }catch(Exception e){toast("GPS başlatılamadı.");locationManager=null;}
    }
    private void stopGps(){
        if(locationManager!=null){try{locationManager.removeUpdates(this);}catch(Exception ignored){}locationManager=null;}
        speedKmh=-1;lastLocationAt=0;speedText.setText("-- km/sa");gpsButton.setText("GPS hızını başlat");
    }
    @Override public void onLocationChanged(Location l){
        if(l.hasSpeed()){speedKmh=l.getSpeed()*3.6f;lastLocationAt=SystemClock.elapsedRealtime();speedText.setText(String.format(Locale.getDefault(),"%.0f km/sa",speedKmh));}
    }
    @Override public void onProviderEnabled(String p){}
    @Override public void onProviderDisabled(String p){speedKmh=-1;speedText.setText("-- km/sa");}
    @Override public void onStatusChanged(String p,int s,Bundle b){}

    private void requestVoice(){
        if(!granted(Manifest.permission.RECORD_AUDIO)){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},11);return;}
        new AlertDialog.Builder(this).setTitle("Hey Vision")
            .setMessage("Uygulama ekranda açıkken mikrofonu dinler. Android konuşma tanıma servisi çevrimiçi hizmet kullanabilir. İstediğinde ses düğmesiyle kapatabilirsin.")
            .setNegativeButton("İptal",null).setPositiveButton("Başlat",(d,w)->startVoice()).show();
    }
    private void startVoice(){
        if(!SpeechRecognizer.isRecognitionAvailable(this)){setVoiceStatus("Android konuşma tanıma servisi yok.");return;}
        stopVoice();voiceActive=true;voiceButton.setText("Sesli dinlemeyi kapat");setVoiceStatus("HEY VISION bekleniyor");
        speech=SpeechRecognizer.createSpeechRecognizer(this);
        speech.setRecognitionListener(new RecognitionListener(){
            public void onReadyForSpeech(Bundle b){}
            public void onBeginningOfSpeech(){}
            public void onRmsChanged(float f){}
            public void onBufferReceived(byte[] b){}
            public void onEndOfSpeech(){}
            public void onPartialResults(Bundle b){}
            public void onEvent(int e,Bundle b){}
            public void onError(int e){
                recognizing=false;if(!voiceActive||speaking)return;
                if(e==SpeechRecognizer.ERROR_NO_MATCH||e==SpeechRecognizer.ERROR_SPEECH_TIMEOUT){scheduleListen(700);return;}
                if(e==SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS||e==SpeechRecognizer.ERROR_CLIENT){stopVoice();setVoiceStatus("Ses tanıma durdu. Yeniden başlat.");return;}
                scheduleListen(1200);
            }
            public void onResults(Bundle b){
                recognizing=false;if(!voiceActive)return;
                ArrayList<String> a=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if(a!=null&&!a.isEmpty())handleVoice(a.get(0));
                if(!speaking)scheduleListen(350);
            }
        });
        listenAgain();
    }
    private void scheduleListen(long delay){main.removeCallbacks(restartListening);if(voiceActive&&resumed)main.postDelayed(restartListening,delay);}
    private void listenAgain(){
        if(!voiceActive||!resumed||recognizing||speaking||speech==null)return;
        Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE,"tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true);
        try{recognizing=true;speech.startListening(i);}catch(Exception e){recognizing=false;scheduleListen(1200);}
    }
    private void stopVoice(){
        voiceActive=false;recognizing=false;speaking=false;main.removeCallbacks(restartListening);
        if(speech!=null){try{speech.cancel();speech.destroy();}catch(Exception ignored){}speech=null;}
        if(tts!=null)tts.stop();
        if(voiceButton!=null)voiceButton.setText("HEY VISION • dinlemeyi başlat");
        if(voiceStatus!=null)setVoiceStatus("Sesli asistan kapalı");
    }
    private void say(String value){
        setVoiceStatus(value);
        if(!voiceActive||!ttsReady){scheduleListen(500);return;}
        speaking=true;if(speech!=null)try{speech.cancel();}catch(Exception ignored){}
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener(){
            public void onStart(String id){}
            public void onDone(String id){main.post(()->{speaking=false;scheduleListen(350);});}
            public void onError(String id){main.post(()->{speaking=false;scheduleListen(500);});}
        });
        if(tts.speak(value,TextToSpeech.QUEUE_FLUSH,null,"vision-response")==TextToSpeech.ERROR){speaking=false;scheduleListen(500);}
    }
    private void handleVoice(String raw){
        String s=Normalizer.normalize(raw.toLowerCase(new Locale("tr","TR")).replace('ı','i'),Normalizer.Form.NFD).replaceAll("\\p{M}+","").replace("'","").trim();
        int wake=s.indexOf("hey vision");if(wake<0)wake=s.indexOf("hey vizyon");
        if(wake<0)return;
        s=s.substring(wake+(s.startsWith("hey vision",wake)?10:10)).trim();
        if(s.isEmpty()){say("Dinliyorum.");return;}
        if(s.contains("kapan")||s.contains("dinlemeyi durdur")){stopVoice();return;}
        if(s.contains("hizimi soyle")||s.contains("hizim kac")||s.contains("hizimi söyle")){say(speedKmh<0?"GPS hız verisi yok.":String.format(Locale.getDefault(),"GPS hızın yaklaşık %.0f kilometre bölü saat.",speedKmh));return;}
        if(s.contains("haritayi ac")||s.contains("haritayi aç")){openMaps("");say("Haritaları açıyorum.");return;}
        if(s.startsWith("navigasyon")||s.startsWith("rota")){String dest=s.replaceFirst("^(navigasyon|rota)\\\\s*(ac|aç)?\\\\s*","").trim();if(!dest.isEmpty()){openMaps(dest);say(dest+" için navigasyon açılıyor.");}else say("Nereye gitmek istiyorsun?");return;}
        if(s.contains("sonraki sarki")||s.contains("sonraki parca")){media(KeyEvent.KEYCODE_MEDIA_NEXT);say("Sonraki parça.");return;}
        if(s.contains("muzigi durdur")||s.contains("muzigi duraklat")){media(KeyEvent.KEYCODE_MEDIA_PAUSE);say("Müziği duraklattım.");return;}
        if(s.contains("muzigi baslat")||s.contains("muzige devam")){media(KeyEvent.KEYCODE_MEDIA_PLAY);say("Müziği başlatıyorum.");return;}
        if(s.contains("spotify ac")){openParked("com.spotify.music");say("Spotify açılıyor.");return;}
        if(s.contains("chatgpt ac")){openParked("com.openai.chatgpt");say("ChatGPT uygulamasını açıyorum. Canlı sohbeti uygulama içinden başlatmalısın.");return;}
        if(s.contains("kamera kaydini baslat")||s.contains("kaydi baslat")){if(camera==null)say("Önce park halinde kamerayı aç.");else startRecording();return;}
        if(s.contains("kaydi durdur")){stopRecording(true);say("Kayıt durduruldu.");return;}
        if(s.endsWith(" ara")||s.startsWith("ara ")){String name=s.startsWith("ara ")?s.substring(4):s.substring(0,s.length()-4);dialContact(name.trim());return;}
        if(s.contains("sesi artir")){((AudioManager)getSystemService(AUDIO_SERVICE)).adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_RAISE,0);say("Ses artırıldı.");return;}
        if(s.contains("sesi kis")){((AudioManager)getSystemService(AUDIO_SERVICE)).adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_LOWER,0);say("Ses azaltıldı.");return;}
        say("Bu komut henüz desteklenmiyor.");
    }

    private void requestContacts(){
        if(!granted(Manifest.permission.READ_CONTACTS)){requestPermissions(new String[]{Manifest.permission.READ_CONTACTS},12);return;}
        say("Aramak istediğin kişinin adını söyle. Örneğin Hey Vision, Mehmet'i ara.");
    }
    private void dialContact(String name){
        if(!granted(Manifest.permission.READ_CONTACTS)){requestContacts();return;}
        try{
            Uri uri=Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,Uri.encode(name));
            Cursor c=getContentResolver().query(uri,new String[]{ContactsContract.PhoneLookup.NUMBER,ContactsContract.PhoneLookup.DISPLAY_NAME},null,null,null);
            if(c!=null){try{if(c.moveToFirst()){String number=c.getString(0);String display=c.getString(1);startActivity(new Intent(Intent.ACTION_DIAL,Uri.parse("tel:"+Uri.encode(number))));say(display+" için arama ekranı açıldı. Aramayı sen onayla.");return;}}finally{c.close();}}
            say("Bu isimde kayıtlı numara bulamadım.");
        }catch(Exception e){say("Rehbere erişemedim.");}
    }

    private void requestCamera(){
        if(!granted(Manifest.permission.CAMERA)){requestPermissions(new String[]{Manifest.permission.CAMERA},13);return;}
        if(speedKmh>5){toast("Kamerayı araç dururken aç.");return;}
        cameraWanted=true;openCamera();
    }
    private void switchCamera(){
        if(recording){toast("Kamera değişmeden önce kaydı durdur.");return;}
        if(speedKmh>5){toast("Kamerayı araç dururken değiştir.");return;}
        lens=lens==Camera.CameraInfo.CAMERA_FACING_BACK?Camera.CameraInfo.CAMERA_FACING_FRONT:Camera.CameraInfo.CAMERA_FACING_BACK;
        closeCamera();cameraWanted=true;openCamera();
    }
    private void openCamera(){
        if(!resumed||!cameraWanted||camera!=null||holder==null||!holder.getSurface().isValid())return;
        try{
            cameraId=-1;
            for(int i=0;i<Camera.getNumberOfCameras();i++){Camera.CameraInfo info=new Camera.CameraInfo();Camera.getCameraInfo(i,info);if(info.facing==lens){cameraId=i;break;}}
            if(cameraId<0)throw new IOException("camera unavailable");
            camera=Camera.open(cameraId);
            Camera.Parameters params=camera.getParameters();
            params.setPreviewFormat(ImageFormat.NV21);
            Camera.Size selected=null;
            for(Camera.Size s:params.getSupportedPreviewSizes()){if(s.width<=640&&s.height<=480&&(selected==null||s.width*s.height>selected.width*selected.height))selected=s;}
            if(selected!=null)params.setPreviewSize(selected.width,selected.height);
            camera.setParameters(params);
            Camera.CameraInfo info=new Camera.CameraInfo();Camera.getCameraInfo(cameraId,info);
            int rotation=getWindowManager().getDefaultDisplay().getRotation()*90;
            displayRotation=info.facing==Camera.CameraInfo.CAMERA_FACING_FRONT?(info.orientation+rotation)%360:(info.orientation-rotation+360)%360;
            camera.setDisplayOrientation(displayRotation);
            camera.setPreviewDisplay(holder);
            camera.setPreviewCallback((data,cam)->analyseFrame(data,cam.getParameters().getPreviewSize().width,cam.getParameters().getPreviewSize().height));
            camera.startPreview();
            cameraButton.setText(lens==Camera.CameraInfo.CAMERA_FACING_BACK?"Arka kamera açık":"Ön kamera açık");
            cameraStatus.setText((lens==Camera.CameraInfo.CAMERA_FACING_BACK?"Arka":"Ön")+" kamera hazır • kayıt kapalı");
        }catch(Exception e){closeCamera();cameraStatus.setText("Kamera açılamadı: "+e.getClass().getSimpleName());}
    }
    private Bitmap rotate(Bitmap src,int degrees){
        if(degrees==0)return src;
        Matrix m=new Matrix();m.postRotate(degrees);
        Bitmap out=Bitmap.createBitmap(src,0,0,src.getWidth(),src.getHeight(),m,true);
        if(out!=src)src.recycle();return out;
    }
    private void analyseFrame(byte[] bytes,int width,int height){
        if(!analysing&&!ocrEnabled)return;
        long now=SystemClock.elapsedRealtime();if(now-lastFrameAt<750||!frameBusy.compareAndSet(false,true))return;
        lastFrameAt=now;byte[] copy=bytes.clone();
        visionExecutor.execute(()->{
            Bitmap bitmap=null;
            try{
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                YuvImage yuv=new YuvImage(copy,ImageFormat.NV21,width,height,null);
                yuv.compressToJpeg(new Rect(0,0,width,height),72,out);
                byte[] jpeg=out.toByteArray();bitmap=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length);
                if(bitmap==null)return;
                bitmap=rotate(bitmap,displayRotation);
                if(analysing&&detector!=null){
                    List<Detection> detections=detector.detect(TensorImage.fromBitmap(bitmap));
                    handleDetections(detections,bitmap.getWidth(),bitmap.getHeight());
                }
                if(ocrEnabled&&textRecognizer!=null&&now-lastOcrAt>1600){
                    lastOcrAt=now;Bitmap ocrBitmap=bitmap.copy(Bitmap.Config.ARGB_8888,false);
                    textRecognizer.process(InputImage.fromBitmap(ocrBitmap,0))
                        .addOnSuccessListener(result->handleOcr(result))
                        .addOnFailureListener(e->main.post(()->cameraStatus.setText("Tabela OCR hatası.")))
                        .addOnCompleteListener(task->ocrBitmap.recycle());
                }
            }catch(Exception e){main.post(()->analysisStatus.setText("Görüntü analizi hatası."));}
            finally{if(bitmap!=null&&!bitmap.isRecycled())bitmap.recycle();frameBusy.set(false);}
        });
    }
    private void handleDetections(List<Detection> detections,int w,int h){
        List<Detection> safe=new ArrayList<>(detections);
        main.post(()->{
            if(overlay!=null)overlay.setResults(safe,w,h);
            StringBuilder labels=new StringBuilder();
            for(Detection d:safe){
                if(d.getCategories().isEmpty())continue;
                String label=d.getCategories().get(0).getLabel();
                if(labels.indexOf(label)<0){if(labels.length()>0)labels.append(" • ");labels.append(label);}
            }
            if(analysisStatus!=null)analysisStatus.setText(labels.length()==0?"Yol analizi: nesne yok":"Algılanan: "+labels);
        });
        trackLead(safe,w,h);
        for(Detection d:safe){
            if(d.getCategories().isEmpty())continue;
            String label=d.getCategories().get(0).getLabel().toLowerCase(Locale.ROOT);
            if(label.equals("stop sign"))announceSign("Dur levhası algılandı.");
            else if(label.equals("traffic light"))announceSign("Trafik ışığı algılandı.");
        }
    }
    private void trackLead(List<Detection> detections,int width,int height){
        if(lens!=Camera.CameraInfo.CAMERA_FACING_BACK)return;
        Detection best=null;float bestHeight=0;
        for(Detection d:detections){
            if(d.getCategories().isEmpty())continue;
            String label=d.getCategories().get(0).getLabel().toLowerCase(Locale.ROOT);
            if(!(label.equals("car")||label.equals("truck")||label.equals("bus")||label.equals("motorcycle")))continue;
            RectF r=d.getBoundingBox();float center=(r.left+r.right)/2f;
            if(center<width*.22f||center>width*.78f||r.bottom<height*.40f)continue;
            if(r.height()>bestHeight){best=d;bestHeight=r.height();}
        }
        long now=SystemClock.elapsedRealtime();
        if(best==null){previousLeadHeight=-1;leadGrowthFrames=0;return;}
        if(previousLeadHeight>0&&lastLeadAt>0){
            float dt=(now-lastLeadAt)/1000f;
            float ratio=bestHeight/previousLeadHeight;
            if(dt>.35f&&dt<3f&&ratio>1.13f)leadGrowthFrames++;else if(ratio<1.04f)leadGrowthFrames=0;
            if(leadGrowthFrames>=3&&now-lastWarningAt>10000){
                lastWarningAt=now;leadGrowthFrames=0;
                main.post(()->{cameraStatus.setText("DİKKAT: Öndeki araç görüntüde hızla büyüyor.");if(voiceActive)say("Dikkat. Öndeki araç hızla yaklaşıyor. Takip mesafeni artır.");});
            }
        }
        previousLeadHeight=bestHeight;lastLeadAt=now;
    }
    private void handleOcr(Text result){
        List<String> candidates=new ArrayList<>();
        for(Text.TextBlock block:result.getTextBlocks()){
            for(Text.Line line:block.getLines()){
                String value=line.getText().trim();String norm=value.toUpperCase(new Locale("tr","TR"));
                if(norm.matches(".*(DUR|STOP|YOL VER|GİRİLMEZ|GIRILMEZ|HIZ SINIRI|HIZ LİMİTİ|SPEED LIMIT|KM/H|KMH).*")||
                   norm.matches("^(20|30|40|50|60|70|80|90|100|110|120)$"))candidates.add(value);
            }
        }
        if(candidates.isEmpty())return;
        String value=candidates.get(0);long now=SystemClock.elapsedRealtime();
        if(value.equalsIgnoreCase(lastSpokenText)||now-lastSpokenSignAt<7000)return;
        lastSpokenText=value;lastSpokenSignAt=now;
        main.post(()->{cameraStatus.setText("Görüntüde okunan yazı: "+value);if(voiceActive)say("Görüntüde "+value+" yazısı var.");});
    }
    private void announceSign(String message){
        long now=SystemClock.elapsedRealtime();if(now-lastSpokenSignAt<7000)return;lastSpokenSignAt=now;
        main.post(()->{if(voiceActive)say(message);});
    }

    private void startRecording(){
        if(recording)return;
        if(camera==null){toast("Önce kamerayı aç.");return;}
        if(lens!=Camera.CameraInfo.CAMERA_FACING_BACK){toast("Yol kaydı için arka kamerayı seç.");return;}
        try{
            File dir=getExternalFilesDir(Environment.DIRECTORY_MOVIES);
            if(dir==null)throw new IOException("storage unavailable");
            if(!dir.exists()&&!dir.mkdirs())throw new IOException("cannot create folder");
            if(dir.getUsableSpace()<300L*1024*1024)throw new IOException("storage low");
            currentVideo=new File(dir,"VISION_"+new SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(new Date())+".mp4");
            Camera.Parameters p=camera.getParameters();Camera.Size best=null;
            List<Camera.Size> videoSizes=p.getSupportedVideoSizes();
            if(videoSizes!=null)for(Camera.Size s:videoSizes){if(s.width<=1280&&s.height<=720&&(best==null||s.width*s.height>best.width*best.height))best=s;}
            if(best==null)best=p.getPreviewSize();
            camera.setPreviewCallback(null);camera.unlock();
            recorder=new MediaRecorder();recorder.setCamera(camera);
            recorder.setVideoSource(MediaRecorder.VideoSource.CAMERA);recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);recorder.setVideoSize(best.width,best.height);
            recorder.setVideoFrameRate(24);recorder.setVideoEncodingBitRate(2500000);
            recorder.setPreviewDisplay(holder.getSurface());recorder.setOutputFile(currentVideo.getAbsolutePath());
            recorder.setMaxDuration(600000);recorder.setMaxFileSize(450L*1024*1024);
            recorder.setOnInfoListener((mr,what,extra)->{if(what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED||what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED)main.post(()->stopRecording(true));});
            recorder.setOnErrorListener((mr,what,extra)->main.post(()->stopRecording(false)));
            recorder.prepare();recorder.start();recording=true;recordButton.setText("Kaydı durdur");
            cameraStatus.setText("REC • sessiz video • 10 dk / 450 MB sınırı");
        }catch(Exception e){stopRecording(false);cameraStatus.setText("Kayıt başlatılamadı: "+e.getClass().getSimpleName());}
    }
    private void stopRecording(boolean show){
        if(recorder==null)return;boolean valid=recording;
        try{if(recording)recorder.stop();}catch(Exception e){valid=false;}
        try{recorder.reset();recorder.release();}catch(Exception ignored){}recorder=null;recording=false;
        if(camera!=null){try{camera.lock();camera.setPreviewCallback((data,cam)->analyseFrame(data,cam.getParameters().getPreviewSize().width,cam.getParameters().getPreviewSize().height));camera.startPreview();}catch(Exception ignored){}}
        if(recordButton!=null)recordButton.setText("Sessiz kaydı başlat");
        if(show&&cameraStatus!=null){
            if(valid&&currentVideo!=null&&currentVideo.exists()&&currentVideo.length()>0)cameraStatus.setText("Video kaydedildi: "+currentVideo.getName());
            else cameraStatus.setText("Kayıt tamamlanamadı; dosyayı kontrol et.");
        }
    }
    private void closeCamera(){
        cameraWanted=false;stopRecording(false);
        if(camera!=null){try{camera.setPreviewCallback(null);camera.stopPreview();camera.release();}catch(Exception ignored){}camera=null;}
        if(cameraButton!=null)cameraButton.setText("Kamerayı aç (arka)");
        if(overlay!=null)overlay.clear();
        if(cameraStatus!=null)cameraStatus.setText("Kamera kapalı.");
    }

    @Override public void surfaceCreated(SurfaceHolder h){holder=h;if(cameraWanted)openCamera();}
    @Override public void surfaceChanged(SurfaceHolder h,int f,int w,int z){}
    @Override public void surfaceDestroyed(SurfaceHolder h){closeCamera();}
    @Override protected void onResume(){super.onResume();resumed=true;main.removeCallbacks(clockTick);main.post(clockTick);}
    @Override protected void onPause(){resumed=false;main.removeCallbacks(clockTick);stopVoice();closeCamera();stopGps();super.onPause();}
    @Override protected void onDestroy(){
        main.removeCallbacksAndMessages(null);visionExecutor.shutdownNow();
        if(detector!=null)try{detector.close();}catch(Exception ignored){}
        if(textRecognizer!=null)textRecognizer.close();
        if(tts!=null){tts.stop();tts.shutdown();}
        super.onDestroy();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==10&&(granted(Manifest.permission.ACCESS_FINE_LOCATION)||granted(Manifest.permission.ACCESS_COARSE_LOCATION)))startGps();
        if(request==11&&granted(Manifest.permission.RECORD_AUDIO))requestVoice();
        if(request==12&&granted(Manifest.permission.READ_CONTACTS))say("Aramak istediğin kişinin adını söyle.");
        if(request==13&&granted(Manifest.permission.CAMERA))requestCamera();
    }

    private static class DetectionOverlay extends View{
        private final Paint box=new Paint(3),label=new Paint(3),background=new Paint(3);
        private List<Detection> results=new ArrayList<>();private int imageW=1,imageH=1;
        DetectionOverlay(Context c){super(c);box.setColor(CYAN);box.setStyle(Paint.Style.STROKE);box.setStrokeWidth(4f);label.setColor(Color.WHITE);label.setTextSize(28f);background.setColor(0xaa101823);}
        void setResults(List<Detection> r,int w,int h){results=r;imageW=Math.max(1,w);imageH=Math.max(1,h);postInvalidate();}
        void clear(){results.clear();postInvalidate();}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);float sx=getWidth()/(float)imageW,sy=getHeight()/(float)imageH;
            for(Detection d:results){
                RectF r=d.getBoundingBox();float l=r.left*sx,t=r.top*sy,rr=r.right*sx,b=r.bottom*sy;
                c.drawRect(l,t,rr,b,box);
                String name=d.getCategories().isEmpty()?"object":d.getCategories().get(0).getLabel();
                c.drawRect(l,t-32,l+label.measureText(name)+12,t,background);c.drawText(name,l+6,t-7,label);
            }
        }
    }
}
