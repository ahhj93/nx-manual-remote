#!/usr/bin/env python3
"""Add the hooks of NX Manual Remote to an APK decoded with `apktool d`.

Usage: patch.py <decoded-apk-folder>
"""
import os
import re
import sys

if len(sys.argv) != 2:
    sys.exit(__doc__)
P = os.path.join(sys.argv[1], 'smali/com/samsungimaging/connectionmanager/app/pullservice/demo/rvf/')
C='Lcom/samsungimaging/connectionmanager/app/pullservice/demo/rvf/'
f=P+'LiveShutter.smali'; s=open(f).read()
assert 'ReflexHud' not in s,'already patched'
fields='''isShotProcessing rvf_title rvf_touchAutoFocus rvf_zoomMain bConnect mActionState mHandleTimer mPhoneCamType mShotState
mShotStateEx mSmartPanelCustomDialogWheel mSmartPanelVisibility nTimerCount nShutterDnUp surfaceViewHeight surfaceViewWidth screenPositoin screenSize
rvf_live_shutter rvf_smart_panel rvf_indicator_bar rvf_smart_panel_icon rvf_menu_button rvf_mode_button rvf_shutter_button rvf_rec_stop_button
rvf_camcorder_button rvf_gallery rvf_rec_title rvf_rec_time rvf_camera_btn_af rvf_progress rvf_smart_panel_flash rvf_smart_panel_wb rvf_smart_panel_metering
rvf_smart_panel_drive rvf_smart_panel_afArea rvf_smart_panel_touchAF rvf_smart_panel_quality rvf_smart_panel_photoSize rvf_smart_panel_movieSize
rvf_smart_panel_streaming_quality rvf_smart_panel_save codec_init rvf_thumbnail streampro
rvf_surface isInitializedCamera'''.split()
for n in fields:
    s,k=re.subn(r'^\.field private ((?:static )?)'+n+':',lambda m:'.field public '+m.group(1)+n+':',s,flags=re.M)
    assert k==1,(n,k)
def method(sig):
    i=s.index('.method '+sig); return i,s.index('.end method',i)
# hook 1: end of initLayout
i,j=method('private initLayout()V'); body=s[i:j]
assert body.count('return-void')==1
body=body.replace('return-void','invoke-static/range {p0 .. p0}, '+C+'ReflexHud;->attach('+C+'LiveShutter;)V\n\n    return-void')
s=s[:i]+body+s[j:]
# hook 2: screenConfigChange, just before the decoder gets the geometry
i,j=method('private screenConfigChange(I)V'); body=s[i:j]
m='    sget-object v22, Lcom/samsungimaging/asphodel/multimedia/FFmpegJNI$Command;->SCREEN_CONFIG_CHANGE'
assert body.count(m)==1
body=body.replace(m,'    invoke-static/range {p0 .. p0}, '+C+'ReflexHud;->adjust('+C+'LiveShutter;)V\n\n'+m)
s=s[:i]+body+s[j:]
# public wrappers for private methods
w=''
for name,arg,target in [('hudTimer','I','setTimer(I)V'),('hudPanel','I','setSmartPanelVisibility(I)V'),('hudOsd','I','setVisibilityOSD(I)V'),('hudResetAF','','resetVisibilityTouchAFFrame()V'),('hudCheck','','checkphonecamtype()V'),('hudReload','','Createchanged()V')]:
    assert '.method private '+target in s,target
    r='{p0, p1}' if arg else '{p0}'
    w+='\n.method public %s(%s)V\n    .locals 0\n\n    invoke-direct %s, %sLiveShutter;->%s\n\n    return-void\n.end method\n'%(name,arg,r,C,target)
# the start of a touch AF or of a new setting: the buttons are switched off as before, without the loading window
assert '.method private setButtonEnabled(Z)V' in s
w+='\n.method public hudWaiting()V\n    .locals 1\n\n    const/4 v0, 0x0\n\n    invoke-direct {p0, v0}, '+C+'LiveShutter;->setButtonEnabled(Z)V\n\n    return-void\n.end method\n'
m=re.findall(r'^\.method static synthetic (access\$\w+)\([^)]*\)V\n(?:(?!^\.end method)[^\n]*\n)*?    invoke-direct \{p0\}, [^\n]*;->actionStart\(\)V',s,flags=re.M)
assert len(m)==1,m
start='->'+m[0]+'('
s=s.rstrip()+'\n'+w
open(f,'w').write(s)
f=P+'LiveShutter$5.smali'; s=open(f).read()
i=s.index('.method public handleMessage('); j=s.index('.end method',i); body=s[i:j]
labels=re.search(r'\.packed-switch 0x0\n((?:\s+:\w+\n)+)',body).group(1).split()
# starts of: resolution, touch AF option, touch AF, flash, stream, shutter speed, aperture, EV, ISO, white balance,
# metering, AF mode, AF area, drive, mode, storage. Quality and movie size never opened the window.
for event in (4,22,24,34,36,42,44,46,48,50,52,54,56,58,64,74):
    label=labels[event]
    m=re.search(r'\n    '+label+r'\n(?:(?!\n    :pswitch|\n    goto)[\s\S])*?(    invoke-static(?:/range)? \{([^}]*)\}, [^\n]*'+re.escape(start)+r'[^\n]*\n)',body)
    assert m and body.count('\n    '+label+'\n')==1,event
    body=body[:m.start(1)]+'    invoke-virtual'+('/range' if '..' in m.group(2) else '')+' {'+m.group(2)+'}, '+C+'LiveShutter;->hudWaiting()V\n'+body[m.end(1):]
open(f,'w').write(s[:i]+body+s[j:])
# no autofocus when the first picture arrives: in the dark it fails, and the NX3000 then leaves
# the remote viewfinder. What followed the autofocus, ReleaseSelfTimer, is sent at once instead.
f=P+'LiveShutter$TimerTaskRun.smali'; s=open(f).read()
i=s.index('.method public run()V'); j=s.index('.end method',i); body=s[i:j]
assert body.count('LiveShutter;->doAction(ILjava/lang/String;)V')==3
for af in ('0x9','0xa','0xc'): # AF, MULTIAF, touchAF
    body,k=re.subn(r'^    const/16 v1, '+af+'$','    const/16 v1, 0xd',body,flags=re.M)
    assert k==1,(af,k)
open(f,'w').write(s[:i]+body+s[j:])
f=P+'dialog/CustomDialogListMenu.smali'; s=open(f).read()
i=s.index('.method protected onCreate('); j=s.index('.end method',i); b=s[i:j]; assert b.count('return-void')==1
b=b.replace('return-void','iget-object v0, p0, '+C+'dialog/CustomDialogListMenu;->rvf_itemListView:Landroid/widget/ListView;\n\n    invoke-static {p0, v0}, '+C+'ReflexHud;->styleDialog(Landroid/app/Dialog;Landroid/widget/ListView;)V\n\n    return-void')
s=s[:i]+b+s[j:]; open(f,'w').write(s)

# the video player state, for StreamReset
R = os.path.join(sys.argv[1], 'smali/com/samsungimaging/')
f = R + 'asphodel/multimedia/FFmpegJNI.smali'; s = open(f).read()
for n in ('m_ffmpegMainThread', 'm_frameCount'):
    s, k = re.subn(r'^\.field private static ' + n + ':', '.field public static ' + n + ':', s, flags=re.M)
    assert k == 1, (n, k)
open(f, 'w').write(s)


def after(path, method_sig, anchor, call):
    """Insert a static call right after the only line of the method that contains the anchor."""
    s = open(path).read()
    i = s.index('.method ' + method_sig); j = s.index('.end method', i)
    lines = s[i:j].split('\n')
    hits = [k for k, l in enumerate(lines) if anchor in l]
    assert len(hits) == 1, (path, anchor, len(hits))
    assert 'move-result' not in next(l for l in lines[hits[0] + 1:] if l.strip()), anchor
    lines.insert(hits[0] + 1, '\n    ' + call)
    open(path, 'w').write(s[:i] + '\n'.join(lines) + s[j:])


ON_CREATE = 'protected onCreate(Landroid/os/Bundle;)V'
JOURNAL = 'invoke-static/range {p0 .. p0}, ' + C + 'Journal;->start(Landroid/content/Context;)V'
after(R + 'connectionmanager/app/cm/Main.smali', ON_CREATE, 'BaseGalleryActivity;->onCreate(', JOURNAL)
after(R + 'connectionmanager/app/pullservice/PullService.smali', ON_CREATE, 'BaseActivity;->onCreate(', JOURNAL)
after(P + 'LiveShutter.smali', 'public onCreate(Landroid/os/Bundle;)V', 'FFmpegJNI;->construct(',
      'invoke-static/range {p0 .. p0}, ' + C + 'StreamReset;->begin(' + C + 'LiveShutter;)V')

# the photo after a shot: fetched when the app would not download it, else read once saved
TASK = 'LiveShutter$ShotPrepareTask'
after(P + TASK + '.smali', 'protected varargs doInBackground([Ljava/lang/String;)Ljava/lang/Boolean;', 'Trace;->d(',
      'iget-object v0, p0, ' + C + TASK + ';->this$0:' + C + 'LiveShutter;\n\n'
      '    invoke-static {v0}, ' + C + 'Review;->fetch(' + C + 'LiveShutter;)V')
after(R + 'connectionmanager/app/pullservice/controller/DeviceController.smali', 'public shotAct(Ljava/lang/String;)V', 'const/16 v9, 0x1d',
      'invoke-static/range {p0 .. p0}, ' + C + 'Review;->shotDone(' + 'Lcom/samsungimaging/connectionmanager/app/pullservice/controller/DeviceController;)V')
after(R + 'connectionmanager/app/pullservice/util/Graph.smali', 'public static getThumbnail(Ljava/lang/String;)', '.prologue',
      'invoke-static/range {p0 .. p0}, ' + C + 'Review;->saved(Ljava/lang/String;)V')

# the live view: drawn by LiveView, with the original code as a fallback
SCREEN = 'Lcom/samsungimaging/asphodel/multimedia/FFmpegScreen;'
f = R + 'asphodel/multimedia/FFmpegScreen.smali'; s = open(f).read()
i = s.index('.method public drawScreen(Landroid/graphics/Bitmap;)I'); j = s.index('.end method', i); b = s[i:j]
assert b.count('.prologue') == 1 and '.locals 12' in b
b = b.replace('.prologue', """.prologue
    sget-object v0, SCREEN->m_surfaceHolder:Landroid/view/SurfaceHolder;

    iget v1, p0, SCREEN->m_curCameraRotate:I

    iget v2, p0, SCREEN->m_curScreenType:I

    iget-object v3, p0, SCREEN->m_screenPositoin:[[I

    aget-object v3, v3, v2

    iget-object v4, p0, SCREEN->m_screenSize:[[I

    aget-object v4, v4, v2

    invoke-static {v0, p1, v1, v3, v4}, LIVE->draw(Landroid/view/SurfaceHolder;Landroid/graphics/Bitmap;I[I[I)I

    move-result v0

    if-gtz v0, :original_drawing

    return v0

    :original_drawing""".replace('SCREEN', SCREEN).replace('LIVE', C + 'LiveView;'))
open(f, 'w').write(s[:i] + b + s[j:])

# the native player: 32-bit RGBA frames instead of RGB565, and 4 frames waiting to be
# shown instead of 9 or 16 (half a second of delay)
f = R + 'asphodel/multimedia/FFmpegJNI.smali'; s = open(f).read()
i = s.index('.method private static onInitPictureQueue('); j = s.index('.end method', i); b = s[i:j]
assert b.count('const/16 v2, 0x1b') == 1
s = s[:i] + b.replace('const/16 v2, 0x1b', 'const/16 v2, 0x1c') + s[j:]; open(f, 'w').write(s)

# the same for other frame rates, which take the value of the command line. One decoding
# thread: with several, the decoder holds back one frame per processor core. The last two
# log each frame received and shown, for LiveDelay
f = P + 'LiveShutter.smali'; s = open(f).read()
i = s.index('.method private getInitialUserInput()'); j = s.index('.end method', i); b = s[i:j]
assert b.count('const/16 v1, 0xf\n') == 1 and b.count('"ffplay -livestreaming ') == 1 and '-pictqsize ' in b
b = b.replace('const/16 v1, 0xf\n', 'const/16 v1, 0x4\n').replace('"ffplay ', '"ffplay -threads 1 -profilebitstreamsize -pqget ')
open(f, 'w').write(s[:i] + b + s[j:])


def words(*w):
    return b''.join(x.to_bytes(4, 'little') for x in w)


def native(name, changes):
    path = os.path.join(sys.argv[1], 'lib/armeabi-v7a', name); d = open(path, 'rb').read()
    for old, new in changes:
        assert d.count(old) == 1 and len(old) == len(new), name
        d = d.replace(old, new)
    open(path, 'wb').write(d)


QUEUE = [(words(0xe3a02010, 0xe3a00c03), words(0xe3a02004, 0xe3a00c03)),   # 29 to 31 fps
         (words(0xe3a02009, 0xe3a00e1b), words(0xe3a02004, 0xe3a00e1b))]   # 14 to 16 fps
native('libffplay-neon-jni.so', QUEUE + [
    (words(0xe3a0c02c, 0xe3a03001, 0xe1a01005), words(0xe3a0c01c, 0xe3a03001, 0xe1a01005)),
    # video_refresh(): show a frame as soon as it is decoded, do not wait for its time
    (words(0xeeb48be0, 0xeef1fa10, 0x4a000270), words(0xeeb48be0, 0xeef1fa10, 0xe320f000))])
native('libffplay-jni.so', QUEUE)

# ------------------------------------------------------------------ the look of the other screens
LOOK = 'Lcom/samsungimaging/connectionmanager/look/Look;->'
CM = R + 'connectionmanager/'
APP = 'Lcom/samsungimaging/connectionmanager/'


def edit(path, method_sig, *changes):
    """In one method: (pattern, replacement, number of times the pattern must be found)."""
    s = open(CM + path + '.smali').read()
    i = s.index('.method ' + method_sig); j = s.index('.end method', i); b = s[i:j]
    for old, new, n in changes:
        b, k = re.subn(old, new, b, flags=re.M)
        assert k == n, (path, method_sig, old, k)
    open(CM + path + '.smali', 'w').write(s[:i] + b + s[j:])


def before_return(path, method_sig, call):
    edit(path, method_sig, (r'^    return(-void| v\d+|-object p\d)$', lambda m: '    ' + call + '\n\n' + m.group(0), 1))


edit('app/BaseActivity', ON_CREATE, (r'invoke-virtual \{p0, v0\}, \S+BaseActivity;->setTheme\(I\)V',
                                     'invoke-static {p0, v0}, ' + LOOK + 'theme(Landroid/app/Activity;I)V', 1))
HOME = 'invoke-static/range {p0 .. p0}, ' + LOOK + 'home(Landroid/app/Activity;)V'
TURN = 'invoke-static/range {p0 .. p0}, ' + LOOK + 'turn(Landroid/app/Activity;)V'
before_return('app/cm/Main', 'private createContent()V', HOME)
before_return('app/cm/Main', 'private changeMainDescription()V', HOME)
before_return('app/BaseGalleryActivity', 'public onConfigurationChanged(', TURN)
after(CM + 'app/localgallery/LocalGallery.smali', ON_CREATE, '->setContentView(I)V', TURN)
before_return('app/localgallery/LocalGallery', ON_CREATE, 'invoke-static/range {p0 .. p0}, ' + LOOK + 'gallery(Landroid/app/Activity;)V')

# the photos: today, yesterday..., square and sharp thumbnails, the whole screen for one photo
GALLERY = APP + 'gallery/GalleryFragment;'
before_return('gallery/GalleryFragment', 'public varargs setState(', 'invoke-static/range {p0 .. p0}, ' + LOOK + 'state(' + GALLERY + ')V')
before_return('app/BaseGalleryActivity', 'public onPrepareOptionsMenu(',
              'iget-object v0, p0, ' + APP + 'app/BaseGalleryActivity;->mGallery:' + GALLERY + '\n\n'
              '    invoke-static {v0, p1}, ' + LOOK + 'menu(' + GALLERY + 'Landroid/view/Menu;)V')
DAY = (r'(    invoke-virtual \{(v\d+), v\d+\}, Landroid/widget/(?:TextView|CheckBox);->setText\(Ljava/lang/CharSequence;\)V\n)',
       r'\1\n    invoke-static {\2}, ' + LOOK + 'day(Landroid/widget/TextView;)V\n', 1)
edit('gallery/GalleryAdapter', 'protected bindGroupView(', DAY)
edit('app/pullservice/demo/ml/adapter/ExpandableListAdapter', 'public getGroupView(', DAY)
edit('gallery/GalleryAdapter', 'private initCoordinate()V', (r'0x3f400000    # 0.75f', '0x3f800000    # 1.0f', 1))
edit('gallery/GalleryAdapter', 'protected newChildView(',
     (r'(const/16 v\d+), 0x1c$', r'\1, 0xe', 1), (r'(const/16 v\d+), 0x24$', r'\1, 0xe', 1), (r'(const/16 v\d+), 0x2b$', r'\1, 0x10', 1))
edit('util/ImageLoader', 'private getBitmap(JLjava/lang/String;I)', (r', 0x64$', ', 0x168', 2), (r'0x42c80000    # 100.0f', '0x43b40000    # 360.0f', 2))
for path in ('app/localgallery/LocalGallery', 'app/pushservice/common/CommonPushService', 'app/cm/Main', 'app/pullservice/PullService'):
    s = open(CM + path + '.smali').read()    # the small ones saved by the original app are left aside
    assert s.count('"thumbnail"') == 1
    open(CM + path + '.smali', 'w').write(s.replace('"thumbnail"', '"thumbnail360"'))

# the photos of the camera: colours come from the layouts, the copy button says how many
COLOUR = r'^    invoke-virtual \{v\d+, v\d+\}, Landroid/widget/Button;->setTextColor\(I\)V\n'
for path, n in (('app/pullservice/demo/ml/FileSharing', 5), ('app/pullservice/demo/ml/FileSharing$3', 1)):
    s, k = re.subn(COLOUR, '', open(CM + path + '.smali').read(), flags=re.M)
    assert k == n, (path, k)
    open(CM + path + '.smali', 'w').write(s)
before_return('app/pullservice/demo/ml/FileSharing', 'private onChangedSelectItemCount()V',
              'invoke-static/range {p0 .. p0}, ' + LOOK + 'copy(Landroid/app/Activity;)V')
edit('app/pullservice/demo/ml/adapter/ExpandableListAdapter', 'public getChildView(',
     (r'^    invoke-virtual \{v\d+, v\d+\}, Landroid/widget/CheckBox;->setButtonDrawable\(I\)V\n', '', 2))
edit('app/pullservice/demo/ml/FileSharing', 'protected onCreateDialog(I)',
     (r'(    const v10, 0x7f0a0012\n\n    invoke-virtual \{(v\d+), v10\}, Landroid/widget/TextView;->setText\(I\)V\n)',
      r'\1\n    invoke-static {\2}, ' + LOOK + 'guide(Landroid/widget/TextView;)V\n', 1))

# the cameras
before_return('dialog/SearchAPDialog$2', 'public getView(', 'invoke-static {p2}, ' + LOOK + 'row(Landroid/view/View;)V')
before_return('dialog/PairedCameraDialog$InternalAdapter', 'public bindView(', 'invoke-static {p1}, ' + LOOK + 'row(Landroid/view/View;)V')
before_return('dialog/SearchAPDialog', 'protected onStart()V', 'invoke-static {p0}, ' + LOOK + 'sheet(Landroid/app/Dialog;)V')
edit('dialog/SearchAPDialog', 'protected onStart()V',
     (r'invoke-virtual (\{v\d+\}), Landroid/widget/Toast;->show\(\)V', r'invoke-static \1, ' + LOOK + 'show(Landroid/widget/Toast;)V', 1))
edit('dialog/PasswordDialog', 'protected onStart()V',
     (r'(    invoke-virtual \{p0, (v\d+)\}, \S+PasswordDialog;->setTitle\(Ljava/lang/CharSequence;\)V)',
      r'    invoke-static {\2}, ' + LOOK + r'camera(Ljava/lang/CharSequence;)Ljava/lang/CharSequence;\n\n    move-result-object \2\n\n\1', 1))

print('patch: ok')
