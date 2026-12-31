#!/usr/bin/env python3
"""Fake cameras to try the app without a real one. See docs/PROTOCOL.md.

    fake_camera.py --host 192.168.107.1 --photo photo.jpg --video live.h264

The live view is an H.264 file with one access unit delimiter per image, for example:
    ffmpeg -f lavfi -i testsrc2=s=640x424:r=30 -t 10 -vf pad=640:480:0:28 -c:v libx264 -profile:v main \\
        -tune zerolatency -g 30 -x264-params aud=1:repeat-headers=1 live.h264
"""
import argparse, glob, os, re, socket, struct, sys, threading, time

p = argparse.ArgumentParser()
p.add_argument('--host', default='192.168.107.1')
p.add_argument('--log')
p.add_argument('--photo')
p.add_argument('--video')
p.add_argument('--model', default='NX3000', choices=['NX3000', 'NX1000', 'WB250F', 'NX300'],
               help='the last three have no server on port 7788; the settings of the exposure are only on the first')
p.add_argument('--mode', default='RVF', choices=['RVF', 'MobileLink', 'SelectivePush', 'AutoShare'])
p.add_argument('--files', type=int, default=230, help='photos on the card, in MobileLink mode')
p.add_argument('--card', default='', help='a folder with the photos of the card, instead of the same one again and again: see tools/scenes.py')
p.add_argument('--default', action='append', default=[], help='DriveValue=Continuous')
p.add_argument('--zoom', type=int, default=0)
p.add_argument('--slow', type=float, default=0, help='seconds before the answer to a setting')
p.add_argument('--refuse', type=int, default=0, help='status of the first answers to the pairing, e.g. 401')
p.add_argument('--ask', type=float, default=0, help='seconds the owner needs to allow the phone')
p.add_argument('--dark', action='store_true', help='focus fails and the camera leaves')
p.add_argument('--stuck', action='store_true', help='with --back: no live view then, until its viewfinder is started again')
p.add_argument('--back', type=float, default=0, help='with --dark: seconds before it comes back, once, with its first settings')
p.add_argument('--blurred', action='store_true', help='focus fails')
p.add_argument('--ratio', default='0')
p.add_argument('--live', default='end', choices=['end', 'keep', 'stall'],
               help='what a photo does to the live view: ends it, pauses it as an NX3000, or leaves it open and silent')
p.add_argument('--switch', default='event', choices=['event', 'restart', 'tell', 'silent', 'refuse', 'stay', 'leave'],
               help='when it is asked for its other mode: says it in an event, as an NX3000, starts its server again, '
                    'tells the new mode as after a hello, says nothing, refuses, says yes and stays, or never comes back')
p.add_argument('--idle', type=float, default=0, help='seconds before it enters its mode')
p.add_argument('--silent', action='store_true', help='the live view sends nothing until its quality is chosen')
p.add_argument('--bursts', action='store_true', help='after a photo, the live view has gaps. Opened again, it sends nothing until the viewfinder is started again')
p.add_argument('--by-hand', choices=['told', 'answered'],
               help='the lens is switched to manual focus after the first focus: says so in an event, or only when it has to focus')
p.add_argument('--flash', default='', choices=['', 'off', 'moves'],
               help='no flash on it, or one that is taken off after a flash mode was chosen, and put back after 2 s')
p.add_argument('--photo-speed', type=float, default=0, help='KB/s of a photo that was just taken, as when the Wi-Fi is weak')
p.add_argument('--photo-cut', type=int, default=0, help='KB after which its first connection ends')
p.add_argument('--range', action='store_true', help='it can send only the end of a file')
p.add_argument('--places', default='', choices=['', 'state', 'shot', 'wrong', 'refused'],
               help='it writes the position in its photos: the one given with GetInfomation, or with ShotWithGPS, or another one. Or it refuses both')
p.add_argument('--turn', default='', help='letters of RVF_ROTATION_STATUS sent every 3 s')
A = p.parse_args()

RECENT = A.model == 'NX3000'
# how the phone must call itself
GREETING = 'SEC_RVF_ML_' if RECENT else 'SEC_DSC_' if A.mode == 'MobileLink' else 'SEC_RVF_'
REFUSALS = [3 if A.refuse else 0]
T0 = time.time()
OUT = open(A.log, 'w') if A.log else sys.stdout
LOCK = threading.Lock()


def log(*a):
    with LOCK:
        OUT.write('%7.3f %s\n' % (time.time() - T0, ' '.join(str(x) for x in a)))
        OUT.flush()


ACTIONS = {
    'GetInfomation': 'GPSINFO', 'SetResolution': 'RESOLUTION', 'MULTIAF': '', 'setTouchAFOption': 'TOUCH_AF_OPTION',
    'touchAF': 'AFPOSITION', 'ReleaseSelfTimer': 'RELEASETIMER', 'Shot': '', 'ShotWithGPS': 'GPSINFO', 'SetLED': 'LEDTIME', 'SetFlash': 'FLASHMODE',
    'SetStreamQuality': 'Quality', 'SetShutterSpeed': 'ShutterSpeedValue', 'SetAperture': 'ApertureValue', 'SetEV': 'EVValue',
    'SetISO': 'ISOValue', 'SetWB': 'WBValue', 'SetMetering': 'MeteringValue', 'SetDrive': 'DriveValue', 'SetQuality': 'QualityValue',
    'SetDialMode': 'DialModeValue', 'SetMovieResolution': 'MovieResolutionValue', 'StartRecord': '', 'StopRecord': '',
    'StartShot': 'DriveValue', 'StopShot': 'DriveValue', 'StartZoom': 'ZoomDirection', 'StopZoom': 'ZoomDirection',
    'SetFileSave': 'FileSaveValue', 'SetAFArea': 'AFAreaValue', 'touchAFPoint': 'AFPOSITION', 'HeartBeat': 'Duration'}
BROWSE = 'ObjectID BrowseFlag Filter StartingIndex RequestedCount SortCriteria'
if A.model == 'NX1000':
    ACTIONS = {'Browse': BROWSE, 'GetIP': '', 'GetInfomation': '', 'SetResolution': 'RESOLUTION', 'ZoomIN': '', 'ZoomOUT': '', 'MULTIAF': '',
               'Shot': '', 'ShotWithGPS': 'GPSINFO', 'ReleaseSelfTimer': 'RELEASETIMER', 'SetLED': 'LEDTIME', 'SetFlash': 'FLASHMODE'}
elif A.model == 'WB250F':
    ACTIONS = {'GetInfomation': '', 'AF': '', 'AFRELEASE': '', 'Shot': 'REQUESTIMAGE', 'ZoomIN': '', 'ZoomOUT': '', 'SetFlash': 'FLASHMODE',
               'SetStreamQuality': 'Quality'}
elif A.model == 'NX300':
    ACTIONS = {'Browse': BROWSE}
else:
    ACTIONS['Browse'] = BROWSE
    ACTIONS['SetTotalCopyItems'] = 'TotalNumber'
    ACTIONS['SetOperationState'] = 'StateEvent'
    ACTIONS['GetDeviceConfiguration'] = ''


def options(values, tag='S'):
    return '<Supports>%s</Supports>' % ''.join('<%s>%s</%s>' % (tag, v, tag) for v in values)


SPEEDS = '30 15 8 4 2 1 0.5 1/4 1/8 1/15 1/30 1/60 1/80 1/100 1/125 1/160 1/180'.split()
STOPS = 'F4.0 F4.5 F5.0 F5.6 F6.3 F7.1 F8.0 F9.0 F10 F11 F13 F16 F22'.split()
SIZES = ['5472x3648 3:2', '3888x2592 3:2', '2976x1984 3:2', '1728x1152 3:2', '5472x3080 16:9', '1920x1080 16:9', '3648x3648 1:1', '1024x1024 1:1']
NOW = {'DialModeValue': 'M', 'ShutterSpeedValue': '1/125', 'ApertureValue': 'F4.0', 'EVValue': '0.0', 'ISOValue': '400', 'WBValue': 'Auto',
       'MeteringValue': 'Multi', 'DriveValue': 'Single', 'QualityValue': 'RAW+JPEG', 'RESOLUTION': '5472x3648',
       'MovieResolutionValue': '1920x1080 (25p)', 'FLASHMODE': 'Off', 'TOUCH_AF_OPTION': 'Touch AF', 'AFAreaValue': 'Selection AF',
       'FileSaveValue': 'Camera', 'Quality': 'high'}
for d in A.default:
    k, v = d.split('=', 1)
    NOW[k] = v
FIRST = dict(NOW)
SHOTS = [2433]
PHOTO = [8842]
GONE = threading.Event()
# its live view is broken
STUCK = threading.Event()
OPENED = threading.Event()
# it left once already
LEFT = []
# the lens is in manual focus
BY_HAND = []
# between two modes: nothing answers
AWAY = threading.Event()
SHOOTING = threading.Event()
SUBSCRIBER = []
CALLBACK = []
# what the server for the modes answers: an NX3000 does not change it
TOLD = [A.mode]
# the focus is held
HELD = [False]
WOKEN = threading.Event()


STROBE = ['DETACHED' if A.flash == 'off' else 'ATTACHED']


def shown_flash():
    return '<CurrentFlashDisplay>%s</CurrentFlashDisplay>' % (NOW['FLASHMODE'] if STROBE[0] == 'ATTACHED' else 'Off')


def move_flash():
    """Taken off, then put back. The mode it has then is only known by asking."""
    for status, mode, after in (('DETACHED', 'Off', 1), ('ATTACHED', 'Fill-in', 2)):
        time.sleep(after)
        STROBE[0] = status
        NOW['FLASHMODE'] = mode
        log('FLASH', status)
        event('<RVF_FLASH_STROBE_STATUS>%s</RVF_FLASH_STROBE_STATUS>' % status)


def old_information():
    """What the cameras before 2014 say: photo sizes, flash, zoom."""
    sizes = ''.join('<Resolution><Width>%s</Width><Height>%s</Height></Resolution>' % tuple(s.split()[0].split('x')) for s in SIZES[:4])
    zoom = '<ZoomInfo><DefaultZoom>%d</DefaultZoom><MaxZoom>%d</MaxZoom><MinZoom>0</MinZoom></ZoomInfo>' % (ZOOM[0], A.zoom or (18 if A.model == 'WB250F' else 1))
    return ('<GETINFORMATIONRESULT>' + ('<Version>DSC_1.0</Version>' if A.model == 'WB250F' else '')
            + '<Resolutions>%s<Default>%s</Default></Resolutions>' % (sizes, NOW['RESOLUTION'])
            + '<Flash>%s<Defaultflash>%s</Defaultflash></Flash>' % (options(['off', 'auto', 'fillin'], 'Support'), NOW['FLASHMODE'].lower())
            + zoom + '<AVAILSHOTS>%d</AVAILSHOTS><ROTATION>1</ROTATION></GETINFORMATIONRESULT>' % SHOTS[0])


ZOOM = [0]


def information():
    auto = NOW['DialModeValue'] == 'Auto'
    ev = ['%.1f' % (i / 3) for i in range(-9, 10)]

    def block(tag, values, key=None, more=''):
        if auto and tag in ('EVValue', 'ISOValue', 'WBValue', 'MeteringValue', 'QualityValue'):
            return '<%s><Supports>NA</Supports></%s>' % (tag, tag)
        if auto and tag == 'ShutterSpeedValue':
            # as it was before the live view, whatever the light is: an NX3000 does this
            return '<%s>%s<Default>13</Default></%s>' % (tag, options(values), tag)
        return '<%s>%s<Default>%s</Default>%s</%s>' % (tag, options(values), NOW[key or tag], more, tag)
    sizes = ''.join('<Resolution><Width>%s</Width><Height>%s</Height><Ratio>%s</Ratio></Resolution>'
                    % (*s.split()[0].split('x'), s.split()[1]) for s in SIZES)
    return ('<GETINFORMATIONRESULT><Version>CSC_1.0</Version>' + block('DialModeValue', ['Auto', 'P', 'A', 'S', 'M'])
            + '<Resolutions>%s<Default>%s</Default><Disable><Quality>RAW</Quality></Disable></Resolutions>' % (sizes, NOW['RESOLUTION'])
            + '<Flash>%s<Default>%s</Default></Flash>' % (options(['Off', 'Fill-in', 'Fill-in_Red', '1st_Curtain', '2nd_Curtain'], 'Support'), NOW['FLASHMODE'])
            + '<FlashDisplay>%s%s</FlashDisplay><FlashStrobeStatus>%s</FlashStrobeStatus>' % (options(['Off', 'Fill-in'], 'Support'), shown_flash(), STROBE[0])
            + '<ZoomInfo><DefaultZoom>0</DefaultZoom><MaxZoom>%d</MaxZoom><MinZoom>0</MinZoom></ZoomInfo>' % A.zoom
            + '<AVAILSHOTS>%d</AVAILSHOTS><RemainRecTime>1200</RemainRecTime><ROTATION>0</ROTATION>' % SHOTS[0]
            + '<StreamQuality><Quality><Option>high</Option><Option>low</Option></Quality><Default>%s</Default></StreamQuality>' % NOW['Quality']
            + '<MultiAFMatrixSize>7X3</MultiAFMatrixSize>'
            + block('TouchAF', ['Off', 'Touch AF', 'AF Point'], 'TOUCH_AF_OPTION', '<Disable><AFMode>MF</AFMode></Disable>')
            + '<DefaultFocusState>af</DefaultFocusState>' + block('EVValue', ev)
            + block('ISOValue', 'Auto 100 200 400 800 1600 3200 6400 12800 25600'.split())
            + block('WBValue', 'Auto Daylight Cloudy Fluorescent_W Fluorescent_NW Fluorescent_D Tungsten FlashWB'.split())
            + block('MeteringValue', ['Multi', 'Spot', 'Center-Weighted'])
            + block('DriveValue', ['Single', 'Continuous', 'Timer (2sec)', 'Timer (10sec)'])
            + block('ShutterSpeedValue', SPEEDS) + block('ApertureValue', STOPS)
            + block('QualityValue', ['Super fine', 'Fine', 'Normal', 'RAW', 'RAW+JPEG'])
            + block('MovieResolutionValue', ['1920x1080 (25p)', '1280x720 (25p)', '640x480 (25p)', 'For Sharing'])
            + block('FileSaveValue', ['Smartphone+Camera', 'Camera'], None, '<Disable><Drive>Continuous</Drive><Quality>RAW</Quality></Disable>')
            + '<RatioOffset><Supports><Width>0</Width><Height>28</Height><Ratio>3:2</Ratio></Supports><Supports><Width>0</Width><Height>60</Height>'
              '<Ratio>16:9</Ratio></Supports><Supports><Width>80</Width><Height>0</Height><Ratio>1:1</Ratio></Supports></RatioOffset>'
            + block('AFAreaValue', ['Selection AF', 'Multi AF']) + '</GETINFORMATIONRESULT>')


def urls():
    return ('<StreamUrl><QualityHighUrl>http://%s:7679/livestream.avi</QualityHighUrl><QualityLowUrl>http://%s:7679/qvga_livestream.avi'
            '</QualityLowUrl></StreamUrl>' % (A.host, A.host))


UDN = 'uuid:16a65700-0034-1000-8873-000000000000'
DESCRIPTION = ('<?xml version="1.0"?>\n<root xmlns="urn:schemas-upnp-org:device-1-0"><device><friendlyName>[Camera]' + A.model
               + '</friendlyName><UDN>' + UDN + '</UDN><serviceList>'
               '<service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType><controlURL>/smp_4_</controlURL>'
               '<eventSubURL>/smp_5_</eventSubURL><SCPDURL>/smp_3_</SCPDURL></service></serviceList></device></root>')
SCPD = ('<?xml version="1.0"?>\n<scpd xmlns="urn:schemas-upnp-org:service-1-0"><actionList>'
        + ''.join('<action><name>%s</name><argumentList>%s</argumentList></action>'
                  % (a, ''.join('<argument><name>%s</name><direction>in</direction><relatedStateVariable>T_%s</relatedStateVariable></argument>' % (x, x) for x in i.split())) for a, i in ACTIONS.items())
        + '</actionList><serviceStateTable><stateVariable sendEvents="no"><name>T_GPSINFO</name><dataType>string</dataType></stateVariable>'
        + '</serviceStateTable></scpd>')


class Fault(Exception):
    pass


def run(action, value):
    """The content of the answer."""
    if A.places == 'refused' and re.match(r'[NS]\d', value):
        raise Fault()
    if action == 'GetInfomation':
        WHERE[0] = value
        if A.model == 'NX1000':
            return old_information() + '<GETIPRESULT>http://%s:7679/livestream.avi</GETIPRESULT>' % A.host
        return (information() if RECENT else old_information()) + urls()
    if action in ('ZoomIN', 'ZoomOUT'):
        time.sleep(0.15)
        ZOOM[0] = max(0, min(A.zoom or 18, ZOOM[0] + (1 if action == 'ZoomIN' else -1)))
        return '<CURRENTZOOM>%d</CURRENTZOOM>' % ZOOM[0]
    if action.startswith('Set') or action == 'setTouchAFOption':
        time.sleep(A.slow)
        NOW[ACTIONS[action]] = value
        if action == 'SetStreamQuality':
            WOKEN.set()
        if action == 'SetDialMode':
            return information() + '<RatioChangeStatus>0</RatioChangeStatus>'
        if action == 'SetQuality':
            SHOTS[0] -= 1
            return '<AVAILSHOTS>%d</AVAILSHOTS><RatioChangeStatus>0</RatioChangeStatus>' % SHOTS[0]
        if action == 'SetResolution':
            return '<AVAILSHOTS>%d</AVAILSHOTS><ResolutionRatio>3:2</ResolutionRatio><RatioChangeStatus>%s</RatioChangeStatus>' % (SHOTS[0], A.ratio)
        if action == 'SetFlash' and RECENT:
            if A.flash == 'moves':
                threading.Thread(target=move_flash, daemon=True).start()
            speeds = SPEEDS + ([] if value != 'Off' else ['1/250', '1/1000', '1/4000'])
            threading.Thread(target=event, args=('<RVF_SHUTTER_SPEED_LIST>%s</RVF_SHUTTER_SPEED_LIST>' % ','.join(speeds),)).start()
            return shown_flash()
        if action == 'SetISO':
            threading.Thread(target=event, args=('<RVF_EV_SETUP_VALUE>-0.7</RVF_EV_SETUP_VALUE>',)).start()
        return ''
    if action == 'ReleaseSelfTimer':
        if RECENT and not HELD[0]:
            raise Fault
        HELD[0] = False
        return ''
    if action in ('touchAF', 'MULTIAF', 'AF'):
        time.sleep(0.4)
        HELD[0] = True
        if A.dark and not (A.back and LEFT):
            GONE.set()
            if A.back:
                LEFT.append(1)
                threading.Thread(target=come_back, daemon=True).start()
            raise Fault
        if BY_HAND:
            return '<TOUCHAF_RESULT>AF_MF</TOUCHAF_RESULT>'
        if A.by_hand:
            BY_HAND.append(1)
            if A.by_hand == 'told':
                threading.Timer(0.5, event, ('<RVF_FOCUS_STATUS>1</RVF_FOCUS_STATUS>',)).start()
                threading.Timer(2.5, lambda: (BY_HAND.clear(), event('<RVF_FOCUS_STATUS>0</RVF_FOCUS_STATUS>'))).start()
        good = 'AFFAIL' if A.blurred else 'AFOK' if action == 'touchAF' else 'AFEXTEND_OK'
        return '<TOUCHAF_RESULT>%s</TOUCHAF_RESULT>' % good if action == 'touchAF' else '<AFSTATUS>%s</AFSTATUS>' % good
    if action in ('Shot', 'ShotWithGPS'):
        WRITTEN[0] = value if action == 'ShotWithGPS' and A.places == 'shot' else WHERE[0] if A.places in ('state', 'wrong') else ''
        SHOOTING.set()
        time.sleep(0.5)
        SHOTS[0] -= 1
        PHOTO[0] += 1
        ext = 'SRW' if NOW['QualityValue'] == 'RAW' else 'JPG'
        SHOOTING.clear()
        return ('<AFSHOTRESULT>http://%s:7679/DCIM/101PHOTO/SAM_%d.%s</AFSHOTRESULT><AVAILSHOTS>%d</AVAILSHOTS>'
                % (A.host, PHOTO[0], ext, SHOTS[0]))
    if action == 'StartShot':
        SHOOTING.set()
        return ''
    if action == 'StopShot':
        SHOOTING.clear()
        SHOTS[0] -= 3
        return '<AVAILSHOTS>%d</AVAILSHOTS>' % SHOTS[0]
    if action == 'StopRecord':
        return '<RemainRecTime>1190</RemainRecTime><AVAILSHOTS>%d</AVAILSHOTS><StopRecTime>5</StopRecTime>' % SHOTS[0]
    if action == 'StartRecord':
        return '<RemainRecTime>1200</RemainRecTime>'
    return ''


def read(c):
    q = b''
    while b'\r\n\r\n' not in q:
        b = c.recv(4096)
        if not b:
            return q.decode('latin1')
        q += b
    m = re.search(rb'content-length\s*:\s*(\d+)', q, re.I)
    want = q.index(b'\r\n\r\n') + 4 + (int(m.group(1)) if m else 0)
    while len(q) < want:
        b = c.recv(4096)
        if not b:
            break
        q += b
    return q.decode('latin1')


def serve(port, handle):
    s = socket.socket()
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind((A.host, port))
    s.listen(20)

    def one(c):
        try:
            handle(c)
        except Exception as e:
            log('  closed', port, repr(e))
        finally:
            c.close()

    def loop():
        while True:
            threading.Thread(target=one, args=(s.accept()[0],), daemon=True).start()
    threading.Thread(target=loop, daemon=True).start()


def tell(url, body, extra=''):
    m = re.match(r'http://([^:/]+):(\d+)(/.*)', url)
    s = socket.create_connection((m.group(1), int(m.group(2))), 3)
    s.sendall(('NOTIFY %s HTTP/1.1\r\nHost: %s:%s\r\n%sContent-Length: %d\r\nConnection: Close\r\n\r\n%s'
               % (m.group(3), m.group(1), m.group(2), extra, len(body), body)).encode())
    s.recv(200)
    s.close()


def event(properties):
    for url in SUBSCRIBER:
        try:
            tell(url, '<?xml version="1.0"?>\n<e:propertyset xmlns:e="urn:schemas-upnp-org:event-1-0">%s</e:propertyset>'
                 % ''.join('<e:property>%s</e:property>' % x for x in re.findall(r'<(?:\w+)>[^<]*</\w+>', properties)),
                 'NT: upnp:event\r\nNTS: upnp:propchange\r\n')
        except OSError as e:
            log('event not delivered', e)


def tell_mode(url, now):
    tell(url, '<e:propertyset><e:property><CurrentMode>%s</CurrentMode></e:property>%s</e:propertyset>'
         % (now, '' if now == 'IDLE' else '<e:property><DescriptionURL>http://%s:7676/smp_2_</DescriptionURL></e:property>' % A.host))


def switch(wanted):
    if A.switch == 'stay':
        return
    time.sleep(1 if A.switch == 'event' else 0.4)
    if wanted == 'RVF':
        STUCK.clear()
        OPENED.clear()
    if A.switch == 'event':
        A.mode = wanted
        log('NOW', wanted)
        return event('<OperationState>TransitionTo%s</OperationState>' % ('ML' if wanted == 'MobileLink' else 'RVF'))
    if A.switch != 'silent':
        AWAY.set()
        if A.switch != 'tell':
            announce('ssdp:byebye')
            time.sleep(1.5)
        if A.switch == 'leave':
            return log('LEFT')
    if A.switch != 'silent':
        SUBSCRIBER.clear()
        TOLD[0] = wanted
    A.mode = wanted
    AWAY.clear()
    log('NOW', wanted)
    if A.switch != 'silent':
        tell_mode(CALLBACK[0], wanted)


def mode(c):
    if AWAY.is_set():
        return
    q = read(c)
    if not q:
        return log('MODE nothing asked')
    bye = 'byebye' in q
    log('MODE', q.split('\r\n')[0], 'byebye' if bye else 'alive')
    time.sleep(0.3)
    now = 'IDLE' if time.time() - T0 < A.idle or GONE.is_set() else TOLD[0]
    c.sendall(('HTTP/1.1 200 OK\r\nServer: SEC Mode Server\r\nOperation-Mode: %s\r\nDefault-URL: unavailable\r\n\r\n' % now).encode())
    m = re.search(r'CALLBACK: <([^>]+)>', q)

    def call():
        time.sleep(0.2)
        tell_mode(m.group(1), now)
    if m and not bye:
        CALLBACK[:] = [m.group(1)]
        threading.Thread(target=call, daemon=True).start()


def come_back():
    """As an NX3000 after a focus in the dark. Its network is not acted out here."""
    announce('ssdp:byebye')
    time.sleep(1.5)
    try:
        tell_mode(CALLBACK[0], 'IDLE')
    except OSError:
        log('nobody hears that it left')
    time.sleep(A.back)
    NOW.update(FIRST)
    SUBSCRIBER.clear()
    if A.stuck:
        STUCK.set()
    GONE.clear()
    log('camera is back')


def envelope(action, result):
    return ('<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>'
            '<u:%sResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">%s</u:%sResponse></s:Body></s:Envelope>' % (action, result, action))


def res(name, kind, more):
    return '<res protocolInfo="http-get:*:%s"%s>http://%s:7679/%s</res>' % (kind, more, A.host, name)


def item(i):
    """A photo in three sizes, or a movie. Some have no small version."""
    day = time.strftime('%Y-%m-%d', time.gmtime(1798200000 - (A.files - i) // 40 * 86400))
    if i % 23 == 22 and not CARD:
        name, versions = 'SAM_%04d.MP4' % i, res('ORG_%d.MP4' % i, 'video/mp4:*', ' size="%d"' % len(movie()))
    else:
        name = 'SAM_%04d.JPG' % i
        versions = res('ORG_%d.JPG' % i, 'image/jpeg:DLNA.ORG_PN=JPEG_LRG;DLNA.ORG_OP=01', ' size="%d" resolution="5472x3648"' % len(on_card(i)))
        if i % 7 or CARD:
            versions = (res('SM_%d.JPG' % i, 'image/jpeg:DLNA.ORG_PN=JPEG_SM;DLNA.ORG_CI=1', ' resolution="640x480"') + versions
                        + res('TN_%d.JPG' % i, 'image/jpeg:DLNA.ORG_PN=JPEG_TN;DLNA.ORG_CI=1', ' resolution="160x120"'))
    return ('<item id="I%d" parentID="D" restricted="1"><dc:title>%s</dc:title><dc:date>%s</dc:date><upnp:class>object.item</upnp:class>%s</item>'
            % (i, name, day, versions))


def browse(values):
    """The same photos in two folders, as some servers do."""
    ask = dict(re.findall(r'<(\w+)>([^<]*)', values))
    first, count = int(ask['StartingIndex']), int(ask['RequestedCount'])
    if ask['ObjectID'] == '0':
        every = ['<container id="D%d" parentID="0" childCount="%d"><dc:title>%s</dc:title></container>' % (k, A.files, t)
                 for k, t in enumerate(['All', 'By date'])]
    else:
        every = range(1, A.files + 1)
    part = every[first:first + count]
    if ask['ObjectID'] != '0':
        part = [item(i) for i in part]
    didl = ('<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" '
            'xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">%s</DIDL-Lite>' % ''.join(part))
    return ('<Result>%s</Result><NumberReturned>%d</NumberReturned><TotalMatches>%d</TotalMatches><UpdateID>1</UpdateID>'
            % (didl.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;'), len(part), len(every)))


# the small image that a photo carries, when there is one beside it: see images.sh
THUMB = os.path.join(os.path.dirname(A.photo), 'thumb.jpg') if A.photo else ''
THUMB = open(THUMB, 'rb').read() if os.path.exists(THUMB) else b''
CUTS = [A.photo_cut]


# what the phone said of where it is, as "N175890XE8260", and what is in the last photo
WHERE = ['']
WRITTEN = ['']


def gps(at):
    """The list with the position, for this place in the block."""
    m = re.match(r'([NS])(\d+)X([EW])(\d+)$', WRITTEN[0])
    y, x = int(m.group(2)), int(m.group(4))
    if A.places == 'wrong':
        y //= 100
    after = at + 2 + 4 * 12 + 4

    def angle(s):
        return struct.pack('<IIIIII', s // 3600, 1, s // 60 % 60, 1, s % 60, 1)
    return (struct.pack('<H', 4) + struct.pack('<HHI', 1, 2, 2) + m.group(1).encode() + bytes(3) + struct.pack('<HHII', 2, 5, 3, after)
            + struct.pack('<HHI', 3, 2, 2) + m.group(3).encode() + bytes(3) + struct.pack('<HHII', 4, 5, 3, after + 24) + bytes(4) + angle(y) + angle(x))


def exif():
    """1/40, F4.5, ISO 1600, on 26 December 2026 at 15:28:14."""
    def tag(number, kind, value, count=1):
        return struct.pack('<HHI', number, kind, count) + value
    placed = 'X' in WRITTEN[0]
    more = 8 + 2 + 12 * (2 if placed else 1) + 4
    numbers = more + 2 + 4 * 12 + 4
    tiff = (b'II*\0' + struct.pack('<IH', 8, 2 if placed else 1) + tag(0x8769, 4, struct.pack('<I', more))
            + (tag(0x8825, 4, struct.pack('<I', numbers + 36)) if placed else b'') + bytes(4)
            + struct.pack('<H', 4) + tag(0x829A, 5, struct.pack('<I', numbers)) + tag(0x829D, 5, struct.pack('<I', numbers + 8))
            + tag(0x8827, 3, struct.pack('<HH', 1600, 0)) + tag(0x9003, 2, struct.pack('<I', numbers + 16), 20)
            + bytes(4) + struct.pack('<IIII', 10, 400, 45, 10) + b'2026:12:26 15:28:14\0' + (gps(numbers + 36) if placed else b'') + THUMB)
    return b'\xff\xe1' + struct.pack('>H', len(tiff) + 8) + b'Exif\0\0' + tiff


def photo():
    d = open(A.photo, 'rb').read() if A.photo else b'\xff\xd8\xff\xd9'
    return d[:2] + exif() + d[2:]


CARD = [open(f, 'rb').read() for f in sorted(glob.glob(A.card + '/*.jpg'))] if A.card else []


def on_card(i):
    return CARD[(A.files - i) % len(CARD)] if CARD else photo()


def movie():
    return b'\0' * 3000000


def push(c):
    """The camera sends two photos and a movie, then leaves."""
    q = read(c)
    alive = 'NTS : alive' in q
    log('PUSH', q.split('\r\n')[0], 'alive' if alive else 'byebye')
    c.sendall(b'HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n')
    m = re.search(r'Data-Server\s*:\s*([\d.]+):(\d+)', q)

    def send(name, data):
        s = socket.create_connection((m.group(1), int(m.group(2))), 5)
        s.sendall(('POST /DCIM/101PHOTO/%s HTTP/1.1\r\nHost: %s\r\nContent-Length: %d\r\nExpect: 100-continue\r\n\r\n' % (name, m.group(1), len(data))).encode())
        s.settimeout(10)
        go = s.recv(200)
        s.sendall(data)
        log('PUSH', name, go.split(b'\r\n')[0], s.recv(200))
        s.close()

    def work():
        time.sleep(1)
        send('SAM_0001.JPG', photo())
        send('SAM_0002.JPG', photo())
        send('SAM_0003.MP4', movie())
        s = socket.create_connection((m.group(1), int(m.group(2))), 5)
        s.sendall(b'POST / HTTP/1.1\r\nCommand: Getout\r\nContent-Length: 0\r\n\r\n')
        log('PUSH Getout', s.recv(200).split(b'\r\n')[0])
    if m and alive:
        threading.Thread(target=work, daemon=True).start()


def announce(what):
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, socket.inet_aton(A.host))
    s.bind((A.host, 0))
    kind = 'urn:schemas-upnp-org:service:ConnectionManager:1'
    s.sendto(('NOTIFY * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nLOCATION: http://%s:7676/smp_2_\r\nNT: %s\r\nNTS: %s\r\nUSN: %s::%s\r\n\r\n'
              % (A.host, kind, what, UDN, kind)).encode(), ('239.255.255.250', 1900))
    s.close()
    log('ANNOUNCED', what)


def search(port, place):
    """Answers those who look for a camera."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind(('239.255.255.250', port))
    s.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP, socket.inet_aton('239.255.255.250') + socket.inet_aton(A.host))
    back = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    back.bind((A.host, 0))
    while True:
        q, who = s.recvfrom(4096)
        if q.startswith(b'M-SEARCH'):
            log('SEARCHED on', port)
            back.sendto(('HTTP/1.1 200 OK\r\nLOCATION: http://%s:%s\r\nST: upnp:rootdevice\r\nUSN: %s\r\n\r\n' % (A.host, place, UDN)).encode(), who)


def upnp(c):
    if AWAY.is_set():
        return log('ASKED TOO EARLY')
    q = read(c)
    first = q.split('\r\n')[0]
    path = first.split(' ')[1]

    def send(body, status='200 OK', extra=''):
        c.sendall(('HTTP/1.1 %s\r\nContent-Type: text/xml; charset="utf-8"\r\nContent-Length: %d\r\n%sConnection: close\r\n\r\n%s'
                   % (status, len(body), extra, body)).encode())
    if GONE.is_set():
        log(first, '-> 404, gone')
        return send('', '404 Not Found')
    if first.startswith('SUBSCRIBE'):
        SUBSCRIBER[:] = re.findall(r'CALLBACK: <([^>]+)>', q)
        log(first, SUBSCRIBER)
        send('', extra='SID: uuid:1\r\nTIMEOUT: Second-300\r\n')
        return event('<SystemUpdateID>0</SystemUpdateID><RVF_FOCUS_STATUS>0</RVF_FOCUS_STATUS><RVF_EV_SETUP_VALUE>NULL</RVF_EV_SETUP_VALUE>')
    if first.startswith('UNSUBSCRIBE'):
        log(first)
        SUBSCRIBER.clear()
        return send('')
    if path == '/smp_2_':
        log(first, 'agent', re.findall(r'User-Agent: (.*)\r', q))
        if not re.search(r'User-Agent: ' + GREETING + r'02:', q) or 'Access-Method: manual' not in q:
            return send('', '401 Unauthorized')
        if REFUSALS[0]:
            REFUSALS[0] -= 1
            return send('', '%d Refused' % A.refuse)
        time.sleep(A.ask)
        return send(DESCRIPTION)
    if path == '/smp_3_':
        log(first)
        return send(SCPD)
    action = re.search(r'SOAPACTION: "[^#]*#(\w+)"', q).group(1)
    values = re.search(r'<u:\w+[^>]*>(.*)</u:', q, re.S).group(1)
    log(action, re.sub(r'</\w+>', '', values))
    try:
        if action not in ACTIONS or re.findall(r'<(\w+)>', values) != ACTIONS[action].split():
            log('  BAD ARGUMENTS')
            raise Fault
        if action == 'SetOperationState':
            wanted = {'changeToML': 'MobileLink', 'changeToRVF': 'RVF'}[re.sub(r'<[^>]+>', '', values)]
            if A.switch == 'refuse' or wanted == A.mode:
                raise Fault
            threading.Thread(target=switch, args=(wanted,), daemon=True).start()
            return send(envelope(action, ''))
        if RECENT and (action in ('Browse', 'SetTotalCopyItems', 'GetDeviceConfiguration')) != (A.mode == 'MobileLink'):
            if A.switch != 'stay':
                log('  NOT IN THIS MODE')
            raise Fault
        if action == 'Browse':
            return send(envelope(action, browse(values)))
        result = run(action, re.sub(r'<[^>]+>', '', values).replace('&amp;', '&'))
        send(envelope(action, result))
    except Fault:
        send('<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><s:Fault><detail><UPnPError '
             'xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>501</errorCode><errorDescription>Action Failed</errorDescription></UPnPError>'
             '</detail></s:Fault></s:Body></s:Envelope>', '500 Internal Server Error')


def images():
    data = open(A.video, 'rb').read()
    at = [m.start() for m in re.finditer(rb'\x00\x00\x00\x01\x09', data)] + [len(data)]
    return [data[a:b] for a, b in zip(at, at[1:])]


VIDEO = images() if A.video else []


def block(name, data):
    return name + struct.pack('<I', len(data)) + data + b'\0' * (len(data) % 2)


def media(c):
    q = read(c)
    first = q.split('\r\n')[0]
    path = first.split(' ')[1]
    if 'livestream' in path:
        if GONE.is_set() or AWAY.is_set() or A.mode != 'RVF' or SHOOTING.is_set() or not VIDEO:
            log('LIVE refused' + (', OPENED DURING A PHOTO' if SHOOTING.is_set() else ''))
            return c.sendall(b'HTTP/1.0 404 Not Found\r\n\r\n')
        log('LIVE', first)
        if A.bursts and OPENED.is_set():
            log('LIVE is silent')
            STUCK.set()
        OPENED.set()
        c.sendall(b'HTTP/1.1 206 Partial Content\r\nContent-Type: video/avi\r\nConnection: close\r\n\r\n')
        header = (b'RIFF\0\0\0\0AVI LIST\0\0\0\0hdrl' + block(b'avih', struct.pack('<14I', 0, 0, 0, 272, 0, 0, 1, 0, 640, 480, 0, 0, 0, 0))
                  + b'LIST\0\0\0\0strl' + block(b'strh', b'vidsH264' + struct.pack('<12I', 0, 0, 0, 1001, 30000, 0, 0, 1048576, 10000, 921600, 0, 0))
                  + block(b'strf', struct.pack('<IiiHHIIiiII', 40, 640, 480, 1, 24, 0x34363248, 921600, 0, 0, 0, 0)) + b'LIST\0\0\0\0movi')
        while A.silent and not WOKEN.is_set() or STUCK.is_set():
            time.sleep(0.1)
        c.sendall(header)
        shots = SHOTS[0]
        c.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        t = time.time()
        late = []
        i = 0
        while not GONE.is_set() and not AWAY.is_set() and A.mode == 'RVF':
            if SHOOTING.is_set():
                if A.live == 'end':
                    break
                c.settimeout(0.05)
                while SHOOTING.is_set() or A.live == 'stall':
                    try:
                        if not c.recv(10):
                            return log('LIVE closed by the phone' + (' DURING A PHOTO' if SHOOTING.is_set() else ''))
                    except socket.timeout:
                        pass
                c.settimeout(None)
                c.sendall(header)
                i = 0
                t = time.time()
            late.append(max(0, time.time() - t) * 1000)
            if len(late) == 150: # a busy computer sends them by bursts, which is no fault of the app
                late.sort()
                log('LATE by %d ms, 95%% %d, worst %d' % (late[75], late[142], late[149]))
                late = []
            c.sendall(block(b'00dc', VIDEO[i % len(VIDEO)]))
            i += 1
            if A.bursts and SHOTS[0] < shots and i % 60 == 0:
                time.sleep(1.8)
            t += 1001 / 30000
            time.sleep(max(0, t - time.time()))
        return log('LIVE ended after', i)
    if path.startswith('/ORG_') or path.startswith('/SM_') or path.startswith('/TN_'):
        data = movie() if path.endswith('.MP4') else on_card(int(re.search(r'\d+', path).group()))
        log('FILE', path)
        return c.sendall(('HTTP/1.1 200 OK\r\nContent-Length: %d\r\n\r\n' % len(data)).encode() + data)
    if A.model == 'NX1000' and not path.endswith('_SM'):
        log('PHOTO', first, '-> 404, only a small copy')
        return c.sendall(b'HTTP/1.1 404 Not Found\r\n\r\n')
    if (path.endswith('.JPG') or path.endswith('_SM') and A.model != 'NX3000') and A.photo:
        data = photo()
        size = len(data)
        part = re.search(r'Range: bytes=(\d+)-', q) if A.range else None
        data = data[int(part.group(1)):] if part else data
        log('PHOTO', first, len(data), 'from ' + part.group(1) if part else '')
        c.sendall(('HTTP/1.1 %s\r\nContent-Type: image/jpeg\r\nContent-Length: %d\r\n\r\n' % (
            '206 Partial Content\r\nContent-Range: bytes %s-%d/%d' % (part.group(1), size - 1, size) if part else '200 OK', len(data))).encode())
        if CUTS[0]:
            data = data[:CUTS[0] * 1024]
            CUTS[0] = 0
        t = time.time()
        for i in range(0, len(data), 8192):
            try:
                c.sendall(data[i:i + 8192])
            except OSError:
                return log('PHOTO left by the phone after %d KB' % (i // 1024))
            if A.photo_speed:
                time.sleep(max(0, t + i / 1024 / A.photo_speed - time.time()))
        return
    log('PHOTO', first, '-> 400')
    c.sendall(b'HTTP/1.1 400 Bad Request\r\n\r\n')


if RECENT:
    serve(7788, mode)
if A.mode == 'SelectivePush':
    serve(8100, push)
# an old camera that shares photos is not where the others are: it has to be searched
PLACE = 7676 if RECENT or A.mode == 'RVF' else 9000
serve(PLACE, upnp)
serve(7679, media)
threading.Thread(target=search, args=(1901 if PLACE == 9000 else 1900, '%d/smp_2_' % PLACE), daemon=True).start()
log('camera ready')
while True:
    for letter in A.turn or ' ':
        time.sleep(3)
        if letter != ' ':
            if RECENT:
                event('<RVF_ROTATION_STATUS>%s</RVF_ROTATION_STATUS>' % letter)
            else:
                announce('ssdp:rotation' + letter)
