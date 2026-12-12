package org.aquaplayer.android;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.graphics.Typeface;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import rikka.shizuku.Shizuku;

public final class AquaActivity extends Activity {
    private static final int PICK = 1, SHIZUKU_PERMISSION = 2, BG = 0xff101719, INK = 0xffe0efed, AQUA = 0xff72e4dc, MUTED = 0xff9cb3b3;
    private static final Set<String> AUDIO = new HashSet<>(Arrays.asList("mp3","flac","ogg","opus","wav","m4a","aac","mp4","amr","3gp","mid","midi","webm","mka"));
    private final Handler clock = new Handler(Looper.getMainLooper());
    private final ExecutorService files = Executors.newSingleThreadExecutor();
    private final ArrayList<Track> tracks = new ArrayList<>(), visible = new ArrayList<>();
    private final Map<String,String> telegramSidecars = new HashMap<>();
    private final Map<String,Uri> sidecars = new HashMap<>();
    private MediaPlayer player;
    private int generation, scanGeneration, selected = -1, paintedCue = -2, paintedLetters = -1;
    private boolean ready, seeking, shuffle, repeat, reader;
    private Lyrics timed;
    private String embedded = "";
    private TextView now, lyric, status, time;
    private Button play, lyricsButton;
    private SeekBar seek;
    private EditText search;
    private ListView list;
    private ArrayAdapter<String> adapter;
    private LinearLayout root, library;
    private ScrollView readerView;

    private static final class Track {
        final Uri uri;
        final String name, key, remotePath;
        Track(String path, String name, String key) {
            uri=null; remotePath=path; this.name=name; this.key=key;
        }
        Track(Uri uri, String name, String key) { this.uri=uri; this.name=name; this.key=key; this.remotePath=null; }
    }

    private Shizuku.UserServiceArgs serviceArgs;
    private volatile ITelegramFiles telegram;
    private boolean bound, pendingTelegram;
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (isDestroyed()) return;
            telegram = ITelegramFiles.Stub.asInterface(binder);
            if (pendingTelegram) scanTelegram();
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            telegram = null;
            bound = false;
            if (pendingTelegram) status.setText("Shizuku disconnected. Start it, then tap Telegram.");
        }
    };

    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> {
        if (code != SHIZUKU_PERMISSION || isDestroyed()) return;
        if (result == android.content.pm.PackageManager.PERMISSION_GRANTED) connectTelegram();
        else status.setText("Shizuku permission declined");
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        root = column(); root.setBackgroundColor(BG); root.setPadding(dp(16),dp(10),dp(16),dp(10));
        setContentView(root);
        LinearLayout heading = new LinearLayout(this);
        TextView title=text("aqua",26,AQUA); heading.addView(title,new LinearLayout.LayoutParams(0,dp(52),1));
        heading.addView(button("Folder",this::pick));
        heading.addView(button("Telegram",this::openTelegram)); root.addView(heading);
        serviceArgs = new Shizuku.UserServiceArgs(new ComponentName(this,TelegramFiles.class))
            .processNameSuffix("telegram_files").daemon(false).version(2);
        Shizuku.addRequestPermissionResultListener(permission);
        library=column(); root.addView(library,new LinearLayout.LayoutParams(-1,0,1));
        status=text("Open a music folder to start",14,MUTED); library.addView(status);
        search=new EditText(this);
        search.setSingleLine(); search.setHint("Search tracks"); search.setTextColor(INK); search.setHintTextColor(MUTED);
        search.setTypeface(Typeface.MONOSPACE);
        library.addView(search);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) { filter(); }
            public void afterTextChanged(Editable s) {}
        });
        list=new ListView(this);
        adapter=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1) {
            @Override public View getView(int pos,View recycled,android.view.ViewGroup parent) {
                TextView row=(TextView)super.getView(pos,recycled,parent);
                row.setTypeface(Typeface.MONOSPACE); row.setTextColor(visible.get(pos)==current()?AQUA:INK);
                return row;
            }
        };
        list.setAdapter(adapter); list.setOnItemClickListener((parent,view,position,id)->{
            dismissKeyboard(); start(tracks.indexOf(visible.get(position)));
        });
        library.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        now=text("Nothing playing",17,AQUA); root.addView(now);
        lyric=text("",17,INK); lyric.setVisibility(View.GONE); root.addView(lyric);
        time=text("0:00 / 0:00",13,MUTED); root.addView(time);
        seek=new SeekBar(this); seek.setContentDescription("Playback position"); root.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar bar) { seeking=true; }
            public void onStopTrackingTouch(SeekBar bar) {
                if (ready) player.seekTo(bar.getProgress()); seeking=false;
            }
            public void onProgressChanged(SeekBar bar,int progress,boolean user) {
                if (user && ready) paint(progress,player.getDuration());
            }
        });
        LinearLayout controls=new LinearLayout(this);
        append(controls,button("Prev",()->step(-1,false)));
        play=button("Play",this::toggle); append(controls,play);
        append(controls,button("Next",()->step(1,false)));
        lyricsButton=button("Lyrics",()->showReader(!reader));
        lyricsButton.setEnabled(false); append(controls,lyricsButton); root.addView(controls);
        LinearLayout modes=new LinearLayout(this);
        Button shuffled=button("Shuffle off",null);
        shuffled.setOnClickListener(v->{ shuffle=!shuffle; shuffled.setText(shuffle?"Shuffle on":"Shuffle off"); });
        Button repeated=button("Repeat off",null);
        repeated.setOnClickListener(v->{ repeat=!repeat; repeated.setText(repeat?"Repeat on":"Repeat off"); });
        append(modes,shuffled); append(modes,repeated); root.addView(modes);
        String saved=getPreferences(0).getString("music",null);
        if (saved!=null) scan(Uri.parse(saved));
        clock.post(tick);
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            if (ready && !seeking) {
                int position=player.getCurrentPosition();
                seek.setProgress(position);
                paint(position,player.getDuration());
            }
            clock.postDelayed(this,65);
        }
    };

    private void dismissKeyboard() {
        ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
            .hideSoftInputFromWindow(search.getWindowToken(),0);
    }
    private int dp(int pixels) { return Math.round(getResources().getDisplayMetrics().density*pixels); }
    private LinearLayout column() { LinearLayout v=new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private TextView text(String value,int size,int color) {
        TextView view=new TextView(this); view.setText(value); view.setTextSize(size);
        view.setTextColor(color); view.setTypeface(Typeface.MONOSPACE); return view;
    }
    private Button button(String label,Runnable action) {
        Button button=new Button(this); button.setAllCaps(false); button.setText(label);
        button.setTextColor(INK); button.setTypeface(Typeface.MONOSPACE); button.setMinWidth(0);
        if (action!=null) button.setOnClickListener(view->action.run());
        return button;
    }
    private void append(LinearLayout row,View item) { row.addView(item,new LinearLayout.LayoutParams(0,dp(48),1)); }
    private void pick() {
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent,PICK);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request!=PICK || result!=RESULT_OK || data==null || data.getData()==null) return;
        Uri folder=data.getData();
        try {
            getContentResolver().takePersistableUriPermission(folder,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getPreferences(0).edit().putString("music",folder.toString()).apply();
        } catch (SecurityException ignored) { }
        scan(folder);
    }

    private void scan(Uri folder) {
        pendingTelegram=false;
        int ticket=++scanGeneration;
        status.setText("Scanning music folder…");
        files.execute(()->{
            ArrayList<Track> found=new ArrayList<>();
            HashMap<String,Uri> lrc=new HashMap<>();
            try {
                ArrayDeque<String> directories=new ArrayDeque<>();
                Set<String> visited=new HashSet<>();
                directories.add(DocumentsContract.getTreeDocumentId(folder));
                String[] cols={"document_id","_display_name","mime_type"};
                while (!directories.isEmpty()) {
                    String dir=directories.removeFirst();
                    if (!visited.add(dir)) continue;
                    Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(folder,dir);
                    try (Cursor cursor=getContentResolver().query(children,cols,null,null,null)) {
                        if (cursor==null) continue;
                        while (cursor.moveToNext()) {
                            String id=cursor.getString(0), name=cursor.getString(1), mime=cursor.getString(2);
                            if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) { directories.add(id); continue; }
                            if (name==null) continue;
                            int dot=name.lastIndexOf('.');
                            String ext=dot<0?"":name.substring(dot+1).toLowerCase(Locale.ROOT);
                            String stem=dot<0?name:name.substring(0,dot);
                            String key=dir+'\0'+stem.toLowerCase(Locale.ROOT);
                            Uri uri=DocumentsContract.buildDocumentUriUsingTree(folder,id);
                            if (ext.equals("lrc")) lrc.put(key,uri);
                            else if (AUDIO.contains(ext) || (mime!=null && mime.startsWith("audio/")))
                                found.add(new Track(uri,stem,key));
                        }
                    }
                }
                found.sort(Comparator.comparing(t->t.name,String.CASE_INSENSITIVE_ORDER));
                runOnUiThread(()->{
                    if (ticket!=scanGeneration || isDestroyed()) return;
                    useLibrary(found);
                    sidecars.clear(); sidecars.putAll(lrc);
                    telegramSidecars.clear();
                });
            } catch (RuntimeException error) {
                runOnUiThread(()->{ if (ticket==scanGeneration) status.setText("Could not read folder. Open it again to grant access."); });
            }
        });
    }

    private void useLibrary(List<Track> found) {
        generation++; release(); selected=-1; timed=null; embedded="";
        showReader(false); now.setText("Nothing playing"); lyric.setVisibility(View.GONE);
        lyricsButton.setEnabled(false); seek.setProgress(0); time.setText("0:00 / 0:00");
        tracks.clear(); tracks.addAll(found); filter();
    }

    private void openTelegram() {
        showReader(false);
        try {
            if (!Shizuku.pingBinder()) {
                status.setText("Start Shizuku, then tap Telegram again.");
                return;
            }
            if (Shizuku.getVersion() < 13) {
                status.setText("Telegram requires Shizuku 13 or newer.");
                return;
            }
            if (Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(SHIZUKU_PERMISSION);
                return;
            }
            connectTelegram();
        } catch (RuntimeException error) {
            status.setText("Could not connect to Shizuku. Check its status.");
        }
    }

    private void connectTelegram() {
        pendingTelegram=true;
        status.setText("Connecting to Shizuku…");
        if (telegram!=null && telegram.asBinder().isBinderAlive()) {
            scanTelegram();
            return;
        }
        try {
            bound=true;
            Shizuku.bindUserService(serviceArgs,connection);
            clock.postDelayed(()->{
                if (pendingTelegram && telegram==null) {
                    pendingTelegram=false;
                    status.setText("Shizuku did not connect. Tap Telegram to retry.");
                }
            },10000);
        } catch (RuntimeException error) {
            bound=pendingTelegram=false;
            status.setText("Could not start Shizuku’s Telegram reader.");
        }
    }

    private void scanTelegram() {
        pendingTelegram=false;
        int ticket=++scanGeneration;
        ITelegramFiles service=telegram;
        boolean rootBacked;
        try { rootBacked=Shizuku.getUid()==0; }
        catch (RuntimeException error) { rootBacked=false; }
        final boolean canScanPrivate=rootBacked;
        status.setText("Scanning Telegram downloads…");
        files.execute(()->{
            try {
                if (service==null) throw new IOException("Shizuku disconnected");
                int total=service.scan();
                ArrayList<Track> found=new ArrayList<>();
                Map<String,String> lyrics=new HashMap<>();
                for (int offset=0; offset<total;) {
                    String[] page=service.page(offset);
                    if (page.length==0) break;
                    for (String path:page) {
                        int slash=path.lastIndexOf('/'), dot=path.lastIndexOf('.');
                        int end=dot>slash ? dot : path.length();
                        String key=path.substring(0,end).toLowerCase(Locale.ROOT);
                        if (dot>slash && path.substring(dot+1).equalsIgnoreCase("lrc")) lyrics.put(key,path);
                        else found.add(new Track(path,path.substring(slash+1,end),key));
                    }
                    offset+=page.length;
                }
                found.sort(Comparator.comparing(track->track.name,String.CASE_INSENSITIVE_ORDER));
                runOnUiThread(()->{
                    if (ticket!=scanGeneration || isDestroyed()) return;
                    useLibrary(found);
                    sidecars.clear(); telegramSidecars.clear(); telegramSidecars.putAll(lyrics);
                    if (found.isEmpty() && !canScanPrivate)
                        status.setText("No shared audio found. Start Shizuku with root to scan the private cache.");
                    else if (total<0) status.setText("Telegram folders are unavailable to Shizuku on this device.");
                    else if (found.isEmpty()) status.setText("No playable Telegram downloads found.");
                });
            } catch (IOException | RemoteException | RuntimeException error) {
                runOnUiThread(()->{
                    if (ticket==scanGeneration && !isDestroyed())
                        status.setText("Could not scan Telegram. Check Shizuku and try again.");
                });
            }
        });
    }

    private ParcelFileDescriptor openTelegramFile(String path) throws IOException {
        ITelegramFiles service=telegram;
        if (service==null) throw new IOException("Shizuku disconnected");
        try {
            ParcelFileDescriptor descriptor=service.openFile(path);
            if (descriptor==null) throw new FileNotFoundException(path);
            return descriptor;
        } catch (RemoteException error) { throw new IOException(error); }
    }

    private InputStream openInput(Uri uri, String path) throws IOException {
        if (path!=null && TelegramFiles.privatePath(path)) return new PrivateCacheSource(telegram,path).stream();
        return path!=null ? new ParcelFileDescriptor.AutoCloseInputStream(openTelegramFile(path))
            : getContentResolver().openInputStream(uri);
    }

    private Track current() { return selected>=0 && selected<tracks.size()?tracks.get(selected):null; }
    private void filter() {
        String term=search.getText().toString().toLowerCase(Locale.ROOT);
        visible.clear();
        adapter.setNotifyOnChange(false); adapter.clear();
        for (Track track:tracks) if (track.name.toLowerCase(Locale.ROOT).contains(term)) {
            visible.add(track); adapter.add((track==current()?"▶  ":"   ")+track.name);
        }
        adapter.notifyDataSetChanged();
        status.setText(visible.size()+" / "+tracks.size()+" tracks");
    }
    private void start(int index) {
        if (index<0 || index>=tracks.size()) return;
        int ticket=++generation;
        release(); selected=index; filter();
        Track track=tracks.get(index);
        now.setText(track.name); timed=null; embedded=""; lyric.setVisibility(View.GONE);
        showReader(false); lyricsButton.setEnabled(false); seek.setProgress(0);
        paintedCue=-2; paintedLetters=-1;
        Uri sidecar=sidecars.get(track.key);
        String remoteSidecar=telegramSidecars.get(track.key);
        files.execute(()->{
            Lyrics synced=null; String fallback="";
            if (sidecar!=null || remoteSidecar!=null) try (InputStream in=openInput(sidecar,remoteSidecar)) {
                if (in!=null) synced=Lyrics.parse(in);
            } catch (IOException|SecurityException ignored) { }
            if (synced==null || synced.cues.isEmpty()) {
                synced=null;
                try (InputStream in=openInput(track.uri,track.remotePath)) {
                    if (in!=null) fallback=Lyrics.embedded(in);
                } catch (IOException|SecurityException ignored) { }
            }
            final Lyrics loaded=synced;
            final String transcript=fallback.replace("\u0000","");
            runOnUiThread(()->{
                if (ticket!=generation || isDestroyed()) return;
                timed=loaded; embedded=transcript;
                lyric.setVisibility(timed!=null?View.VISIBLE:View.GONE);
                lyricsButton.setEnabled(!embedded.trim().isEmpty());
                if (lyricsButton.isEnabled()) showReader(true);
            });
        });
        try {
            player=new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            if (track.remotePath==null) player.setDataSource(this,track.uri);
            else if (TelegramFiles.privatePath(track.remotePath)) {
                PrivateCacheSource source=new PrivateCacheSource(telegram,track.remotePath);
                try { player.setDataSource(source); }
                catch (RuntimeException failure) { source.close(); throw failure; }
            } else try (ParcelFileDescriptor descriptor=openTelegramFile(track.remotePath)) {
                player.setDataSource(descriptor.getFileDescriptor());
            }
            player.setOnPreparedListener(mp->{ if (mp!=player) return; ready=true; seek.setMax(mp.getDuration()); mp.start(); play.setText("Pause"); });
            player.setOnCompletionListener(mp->{ if (mp==player) step(1,true); });
            player.setOnErrorListener((mp,what,extra)->{ if (mp==player) { release(); now.setText("Cannot play "+track.name); } return true; });
            player.prepareAsync();
        } catch (IOException|RuntimeException error) { release(); now.setText("Cannot play "+track.name); }
    }

    private void release() {
        ready=false; play.setText("Play");
        if (player!=null) { MediaPlayer previous=player; player=null; previous.release(); }
    }
    private void toggle() {
        if (!ready) { if (player==null && !visible.isEmpty()) start(tracks.indexOf(current()==null?visible.get(0):current())); return; }
        if (player.isPlaying()) { player.pause(); play.setText("Play"); }
        else { player.start(); play.setText("Pause"); }
    }
    private void step(int direction,boolean automatic) {
        if (visible.isEmpty()) { if (automatic) play.setText("Play"); return; }
        int from=visible.indexOf(current());
        int to=from<0?0:from+direction;
        if (shuffle && direction>0 && visible.size()>1)
            to=(from+1+new Random().nextInt(visible.size()-1))%visible.size();
        if (automatic && !repeat && to>=visible.size()) { play.setText("Play"); player.seekTo(0); return; }
        start(tracks.indexOf(visible.get(Math.floorMod(to,visible.size()))));
    }
    private void showReader(boolean open) {
        if (readerView!=null) { root.removeView(readerView); readerView=null; }
        reader=open && !embedded.trim().isEmpty();
        library.setVisibility(reader?View.GONE:View.VISIBLE);
        lyricsButton.setText(reader?"Tracks":"Lyrics");
        if (!reader) return;
        dismissKeyboard();
        readerView=new ScrollView(this);
        TextView words=text(embedded,17,INK);
        words.setPadding(0,dp(8),0,dp(8));
        words.setTextIsSelectable(true); words.setLineSpacing(dp(5),1);
        readerView.addView(words);
        root.addView(readerView,1,new LinearLayout.LayoutParams(-1,0,1));
    }
    @Override public void onBackPressed() { if (reader) showReader(false); else super.onBackPressed(); }
    private String stamp(int ms) { int s=Math.max(ms,0)/1000; return String.format(Locale.ROOT,"%d:%02d",s/60,s%60); }
    private void paint(int position,int duration) {
        String value=stamp(position)+" / "+stamp(duration);
        if (!value.contentEquals(time.getText())) time.setText(value);
        if (timed==null) return;
        int active=timed.current(position);
        if (active<0) { lyric.setText(""); paintedCue=-2; return; }
        Lyrics.Cue cue=timed.cues.get(active);
        long end=active+1<timed.cues.size()?timed.cues.get(active+1).time:duration;
        double fraction=Math.min(1,Math.max(0,(position-cue.time)/(double)Math.max(1,end-cue.time)));
        int count=(int)(cue.line.codePointCount(0,cue.line.length())*fraction);
        int letters=cue.line.offsetByCodePoints(0,count);
        if (active==paintedCue && letters==paintedLetters) return;
        paintedCue=active; paintedLetters=letters;
        SpannableString shown=new SpannableString(cue.line);
        if (letters>0) shown.setSpan(new ForegroundColorSpan(AQUA),0,letters,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        lyric.setText(shown);
    }
    @Override protected void onDestroy() {
        generation++; scanGeneration++; clock.removeCallbacksAndMessages(null);
        Shizuku.removeRequestPermissionResultListener(permission);
        if (bound) {
            try { Shizuku.unbindUserService(serviceArgs,connection,true); }
            catch (RuntimeException ignored) { }
        }
        files.shutdownNow(); release(); super.onDestroy();
    }
}
