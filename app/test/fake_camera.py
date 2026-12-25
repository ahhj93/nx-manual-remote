#!/usr/bin/env python3
"""A fake NX3000 to try the app without a camera. See docs/PROTOCOL.md.

    fake_camera.py --host 192.168.107.1 --photo photo.jpg --video live.h264

The live view is an H.264 file with one access unit delimiter per image, for example:
    ffmpeg -f lavfi -i testsrc2=s=640x424:r=30 -t 10 -vf pad=640:480:0:28 -c:v libx264 -profile:v main \\
        -tune zerolatency -g 30 -x264-params aud=1:repeat-headers=1 live.h264
"""
import argparse, re, socket, struct, sys, threading, time

p = argparse.ArgumentParser()
p.add_argument('--host', default='192.168.107.1')
p.add_argument('--log')
p.add_argument('--photo')
p.add_argument('--video')
p.add_argument('--mode', default='RVF', help='what the camera says about itself')
p.add_argument('--default', action='append', default=[], help='DriveValue=Continuous')
p.add_argument('--zoom', type=int, default=0)
p.add_argument('--slow', type=float, default=0, help='seconds before the answer to a setting')
p.add_argument('--refuse', type=int, default=0, help='status of the first answer to the pairing, e.g. 401')
p.add_argument('--ask', type=float, default=0, help='seconds the owner needs to allow the phone')
p.add_argument('--dark', action='store_true', help='focus fails and the camera leaves')
p.add_argument('--blurred', action='store_true', help='focus fails')
p.add_argument('--ratio', default='0')
p.add_argument('--live', default='end', choices=['end', 'keep', 'stall'],
               help='what a photo does to the live view: ends it, pauses it, or leaves it open and silent')
p.add_argument('--turn', default='', help='letters of RVF_ROTATION_STATUS sent every 3 s')
A = p.parse_args()

T0 = time.time()
OUT = open(A.log, 'w') if A.log else sys.stdout
LOCK = threading.Lock()


def log(*a):
    with LOCK:
        OUT.write('%7.3f %s\n' % (time.time() - T0, ' '.join(str(x) for x in a)))
        OUT.flush()


ACTIONS = {
    'GetInfomation': 'GPSINFO', 'SetResolution': 'RESOLUTION', 'MULTIAF': '', 'setTouchAFOption': 'TOUCH_AF_OPTION',
    'touchAF': 'AFPOSITION', 'ReleaseSelfTimer': 'RELEASETIMER', 'Shot': '', 'SetLED': 'LEDTIME', 'SetFlash': 'FLASHMODE',
    'SetStreamQuality': 'Quality', 'SetShutterSpeed': 'ShutterSpeedValue', 'SetAperture': 'ApertureValue', 'SetEV': 'EVValue',
    'SetISO': 'ISOValue', 'SetWB': 'WBValue', 'SetMetering': 'MeteringValue', 'SetDrive': 'DriveValue', 'SetQuality': 'QualityValue',
    'SetDialMode': 'DialModeValue', 'SetMovieResolution': 'MovieResolutionValue', 'StartRecord': '', 'StopRecord': '',
    'StartShot': 'DriveValue', 'StopShot': 'DriveValue', 'StartZoom': 'ZoomDirection', 'StopZoom': 'ZoomDirection',
    'SetFileSave': 'FileSaveValue', 'SetAFArea': 'AFAreaValue', 'touchAFPoint': 'AFPOSITION', 'HeartBeat': 'Duration'}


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
SHOTS = [2433]
PHOTO = [8842]
GONE = threading.Event()
SHOOTING = threading.Event()
SUBSCRIBER = []


def information():
    auto = NOW['DialModeValue'] == 'Auto'
    ev = ['%.1f' % (i / 3) for i in range(-9, 10)]

    def block(tag, values, key=None, more=''):
        if auto and tag in ('EVValue', 'ISOValue', 'WBValue', 'MeteringValue', 'QualityValue'):
            return '<%s><Supports>NA</Supports></%s>' % (tag, tag)
        return '<%s>%s<Default>%s</Default>%s</%s>' % (tag, options(values), NOW[key or tag], more, tag)
    sizes = ''.join('<Resolution><Width>%s</Width><Height>%s</Height><Ratio>%s</Ratio></Resolution>'
                    % (*s.split()[0].split('x'), s.split()[1]) for s in SIZES)
    return ('<GETINFORMATIONRESULT><Version>CSC_1.0</Version>' + block('DialModeValue', ['Auto', 'P', 'A', 'S', 'M'])
            + '<Resolutions>%s<Default>%s</Default><Disable><Quality>RAW</Quality></Disable></Resolutions>' % (sizes, NOW['RESOLUTION'])
            + '<Flash>%s<Default>%s</Default></Flash>' % (options(['Off', 'Fill-in', 'Fill-in_Red', '1st_Curtain', '2nd_Curtain'], 'Support'), NOW['FLASHMODE'])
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


DESCRIPTION = ('<?xml version="1.0"?>\n<root xmlns="urn:schemas-upnp-org:device-1-0"><device><friendlyName>[Camera]NX3000</friendlyName><serviceList>'
               '<service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType><controlURL>/smp_4_</controlURL>'
               '<eventSubURL>/smp_5_</eventSubURL><SCPDURL>/smp_3_</SCPDURL></service></serviceList></device></root>')
SCPD = ('<?xml version="1.0"?>\n<scpd xmlns="urn:schemas-upnp-org:service-1-0"><actionList>'
        + ''.join('<action><name>%s</name><argumentList>%s</argumentList></action>'
                  % (a, '<argument><name>%s</name><direction>in</direction></argument>' % i if i else '') for a, i in ACTIONS.items())
        + '</actionList></scpd>')


class Fault(Exception):
    pass


def run(action, value):
    """The content of the answer."""
    if action == 'GetInfomation':
        return information() + urls()
    if action.startswith('Set') or action == 'setTouchAFOption':
        time.sleep(A.slow)
        NOW[ACTIONS[action]] = value
        if action == 'SetDialMode':
            return information() + '<RatioChangeStatus>0</RatioChangeStatus>'
        if action == 'SetQuality':
            SHOTS[0] -= 1
            return '<AVAILSHOTS>%d</AVAILSHOTS><RatioChangeStatus>0</RatioChangeStatus>' % SHOTS[0]
        if action == 'SetResolution':
            return '<AVAILSHOTS>%d</AVAILSHOTS><ResolutionRatio>3:2</ResolutionRatio><RatioChangeStatus>%s</RatioChangeStatus>' % (SHOTS[0], A.ratio)
        if action == 'SetISO':
            threading.Thread(target=event, args=('<RVF_EV_SETUP_VALUE>-0.7</RVF_EV_SETUP_VALUE>',)).start()
        return ''
    if action in ('touchAF', 'MULTIAF'):
        time.sleep(0.4)
        if A.dark:
            GONE.set()
            raise Fault
        good = 'AFFAIL' if A.blurred else 'AFOK' if action == 'touchAF' else 'AFEXTEND_OK'
        return '<TOUCHAF_RESULT>%s</TOUCHAF_RESULT>' % good if action == 'touchAF' else '<AFSTATUS>%s</AFSTATUS>' % good
    if action == 'Shot':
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


def mode(c):
    q = read(c)
    bye = 'byebye' in q
    log('MODE', q.split('\r\n')[0], 'byebye' if bye else 'alive')
    time.sleep(0.3)
    c.sendall(('HTTP/1.1 200 OK\r\nServer: SEC Mode Server\r\nOperation-Mode: %s\r\nDefault-URL: unavailable\r\n\r\n' % A.mode).encode())
    m = re.search(r'CALLBACK: <([^>]+)>', q)

    def call():
        time.sleep(0.2)
        tell(m.group(1), '<e:propertyset><e:property><CurrentMode>%s</CurrentMode></e:property>%s</e:propertyset>'
             % ('IDLE' if bye else A.mode, '' if bye else '<e:property><DescriptionURL>http://%s:7676/smp_2_</DescriptionURL></e:property>' % A.host))
    if m and not bye:
        threading.Thread(target=call, daemon=True).start()


def upnp(c):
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
        if A.refuse:
            status, A.refuse = A.refuse, 0
            return send('', '%d Refused' % status)
        time.sleep(A.ask)
        return send(DESCRIPTION)
    if path == '/smp_3_':
        log(first)
        return send(SCPD)
    action = re.search(r'SOAPACTION: "[^#]*#(\w+)"', q).group(1)
    values = re.search(r'<u:\w+[^>]*>(.*)</u:', q, re.S).group(1)
    log(action, re.sub(r'</\w+>', '', values))
    try:
        if action not in ACTIONS or ('<%s>' % ACTIONS[action] not in values if ACTIONS[action] else values.strip()):
            log('  BAD ARGUMENTS')
            raise Fault
        result = run(action, re.sub(r'<[^>]+>', '', values).replace('&amp;', '&'))
        send('<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>'
             '<u:%sResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">%s</u:%sResponse></s:Body></s:Envelope>' % (action, result, action))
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
        if GONE.is_set() or SHOOTING.is_set() or not VIDEO:
            log('LIVE refused' + (', OPENED DURING A PHOTO' if SHOOTING.is_set() else ''))
            return c.sendall(b'HTTP/1.0 404 Not Found\r\n\r\n')
        log('LIVE', first)
        c.sendall(b'HTTP/1.1 206 Partial Content\r\nContent-Type: video/avi\r\nConnection: close\r\n\r\n')
        header = (b'RIFF\0\0\0\0AVI LIST\0\0\0\0hdrl' + block(b'avih', struct.pack('<14I', 0, 0, 0, 272, 0, 0, 1, 0, 640, 480, 0, 0, 0, 0))
                  + b'LIST\0\0\0\0strl' + block(b'strh', b'vidsH264' + struct.pack('<12I', 0, 0, 0, 1001, 30000, 0, 0, 1048576, 10000, 921600, 0, 0))
                  + block(b'strf', struct.pack('<IiiHHIIiiII', 40, 640, 480, 1, 24, 0x34363248, 921600, 0, 0, 0, 0)) + b'LIST\0\0\0\0movi')
        c.sendall(header)
        c.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        t = time.time()
        i = 0
        while not GONE.is_set():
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
            c.sendall(block(b'00dc', VIDEO[i % len(VIDEO)]))
            i += 1
            t += 1001 / 30000
            time.sleep(max(0, t - time.time()))
        return log('LIVE ended after', i)
    if path.endswith('.JPG') and A.photo:
        data = open(A.photo, 'rb').read()
        log('PHOTO', first, len(data))
        c.sendall(('HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nContent-Length: %d\r\n\r\n' % len(data)).encode() + data)
        return
    log('PHOTO', first, '-> 400')
    c.sendall(b'HTTP/1.1 400 Bad Request\r\n\r\n')


serve(7788, mode)
serve(7676, upnp)
serve(7679, media)
log('camera ready')
while True:
    for letter in A.turn or ' ':
        time.sleep(3)
        if letter != ' ':
            event('<RVF_ROTATION_STATUS>%s</RVF_ROTATION_STATUS>' % letter)
