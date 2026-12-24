#!/usr/bin/env python3
"""Add the three ReflexHud hooks to an APK decoded with `apktool d -r`.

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
rvf_smart_panel_streaming_quality rvf_smart_panel_save'''.split()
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
for name,arg,target in [('hudTimer','I','setTimer(I)V'),('hudPanel','I','setSmartPanelVisibility(I)V'),('hudOsd','I','setVisibilityOSD(I)V'),('hudResetAF','','resetVisibilityTouchAFFrame()V'),('hudCheck','','checkphonecamtype()V')]:
    assert '.method private '+target in s,target
    r='{p0, p1}' if arg else '{p0}'
    w+='\n.method public %s(%s)V\n    .locals 0\n\n    invoke-direct %s, %sLiveShutter;->%s\n\n    return-void\n.end method\n'%(name,arg,r,C,target)
s=s.rstrip()+'\n'+w
open(f,'w').write(s)
f=P+'dialog/CustomDialogListMenu.smali'; s=open(f).read()
i=s.index('.method protected onCreate('); j=s.index('.end method',i); b=s[i:j]; assert b.count('return-void')==1
b=b.replace('return-void','iget-object v0, p0, '+C+'dialog/CustomDialogListMenu;->rvf_itemListView:Landroid/widget/ListView;\n\n    invoke-static {p0, v0}, '+C+'ReflexHud;->styleDialog(Landroid/app/Dialog;Landroid/widget/ListView;)V\n\n    return-void')
s=s[:i]+b+s[j:]; open(f,'w').write(s)
print('patch: ok')
