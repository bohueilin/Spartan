#!/usr/bin/env python3
"""Inspect a Spartan release candidate's APK and AAB and record the release evidence.

    python3 -I scripts/release-evidence/inspect_artifacts.py --candidate OUT --evidence DIR \\
        --expect-commit SHA --expect-deps FILE [--expect-version-code N --expect-version-name V]

OUT is build_candidate.sh's output folder (artifacts/app-release-unsigned.apk, artifacts/app-release.aab,
artifacts/mapping.txt, qa-only/*.apk). --candidate needs the full 40-character --expect-commit and
--expect-deps, artifacts/SHA256SUMS and the record of a full build (not --artifacts-only) that ends
with a passing result. --apk, --aab, --mapping and --qa-apk name files directly instead, for example
to check an artifacts-only build; that is not candidate evidence. DIR must be a new or empty folder
outside any git work tree.

Every failed expectation is listed and the exit status is 1. Checks:
  * SHA-256 of each artifact, matching OUT/artifacts/SHA256SUMS, and the build record's commit, mode
    and result
  * aapt2 badging, permissions and xmltree: identity and SDKs, the six requested permissions,
    application flags, exported components with their guards, and the packaged backup rules
  * bundletool dump manifest on the AAB: the same manifest facts as the APK
  * the release APK and the AAB are unsigned; each QA copy has one Android debug signer
    (apksigner verify --print-certs; scheme results and certificate SHA-256 only are stored)
  * zipalign -c -P 16 -v 4, and llvm-readelf -l: every .so LOAD segment aligned to 16 KB or more
  * BUNDLE-METADATA dependency info, whose group:module:version list must equal --expect-deps
  * the embedded VCS revision (--expect-commit), R8 metadata, and the AAB mapping vs mapping.txt
Writes DIR/inventory.json, DIR/SHA256SUMS and raw tool outputs in DIR/raw/. Stores no signer
names or key material. Tools run without JVM option variables. Tools: ANDROID_HOME (build-tools,
NDK), JAVA_HOME (JDK 17), and bundletool from the Gradle modules-2 cache. Expected values mirror
ReleaseManifestTest and BackupRulesTest: change them together.
"""
import argparse
import datetime
import hashlib
import json
import os
import re
import struct
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

ANDROID = 'http://schemas.android.com/apk/res/android'
PACKAGE = 'com.spartan'
MIN_SDK, TARGET_SDK = '26', '36'
PERMISSIONS = {
    'android.permission.POST_NOTIFICATIONS',
    'android.permission.INTERNET',
    'android.permission.WAKE_LOCK',
    'android.permission.ACCESS_NETWORK_STATE',
    'android.permission.RECEIVE_BOOT_COMPLETED',
    'com.spartan.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION',
}
DECLARED_PERMISSION = 'com.spartan.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'  # signature level
EXPORTED = {
    'com.spartan.MainActivity': None,
    'com.spartan.ui.widget.NextActivityWidgetReceiver': None,
    'androidx.glance.appwidget.GlanceRemoteViewsService': 'android.permission.BIND_REMOTEVIEWS',
    'androidx.work.impl.background.systemjob.SystemJobService': 'android.permission.BIND_JOB_SERVICE',
    'androidx.work.impl.diagnostics.DiagnosticsReceiver': 'android.permission.DUMP',
    'androidx.profileinstaller.ProfileInstallReceiver': 'android.permission.DUMP',
    # Caller-verified Health Connect client service; keeping it is an open owner decision.
    'androidx.health.platform.client.impl.sdkservice.HealthDataSdkService': None,
}
APPLICATION = {
    'allowBackup': 'false',
    'fullBackupContent': 'false',
    'usesCleartextTraffic': 'false',
    'debuggable': None,
    'dataExtractionRules': '@xml/data_extraction_rules',
    'networkSecurityConfig': '@xml/network_security_config',
}
RECORDED_ONLY = ('extractNativeLibs',)
BACKUP_EXCLUDES = {('database', '.'), ('sharedpref', '.'), ('file', 'profile/'),
                   ('file', 'datastore/spartan_preferences.preferences_pb')}
BUNDLETOOL = [  # newest cached version of each; guava's -android flavour is skipped
    ('com.android.tools.build', 'bundletool'), ('com.android.tools.build', 'aapt2-proto'),
    ('com.google.guava', 'guava'), ('com.google.guava', 'failureaccess'),
    ('com.google.protobuf', 'protobuf-java'), ('com.google.protobuf', 'protobuf-java-util'),
    ('com.google.dagger', 'dagger'), ('javax.inject', 'javax.inject'),
    ('org.bitbucket.b_c', 'jose4j'), ('org.slf4j', 'slf4j-api'),
]
COMPONENTS = ('activity', 'activity-alias', 'receiver', 'service', 'provider')
APK_VCS = 'META-INF/version-control-info.textproto'
AAB_VCS = 'base/root/META-INF/version-control-info.textproto'
AAB_DEPENDENCIES = 'BUNDLE-METADATA/com.android.tools.build.libraries/dependencies.pb'
AAB_R8 = 'BUNDLE-METADATA/com.android.tools/r8.json'
AAB_MAPPING = 'BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map'
JAR_SIGNATURE = re.compile(r'^META-INF/[^/]+\.(SF|RSA|DSA|EC)$', re.I)
DEBUG_DN = {'CN=Android Debug', 'O=Android', 'C=US'}
# Read by every JVM (or by launch scripts); their values must never reach a tool or the evidence.
JVM_OPTION_VARIABLES = ('JAVA_TOOL_OPTIONS', 'JDK_JAVA_OPTIONS', '_JAVA_OPTIONS', 'JAVA_OPTS', 'GRADLE_OPTS')
PASSED = 'result: all tasks and checks passed'


class Inspection:
    def __init__(self, evidence):
        self.evidence = evidence
        self.raw = os.path.join(evidence, 'raw')
        os.makedirs(self.raw, exist_ok=True)
        self.failures = []
        self.checks = 0

    def expect(self, ok, what):
        self.checks += 1
        what = what.rstrip()
        print(('PASS  ' if ok else 'FAIL  ') + what)
        if not ok:
            self.failures.append(what)
        return ok

    def save(self, name, text):
        with open(os.path.join(self.raw, name), 'w', encoding='utf-8') as out:
            out.write(text)


def version_key(name):
    return tuple(int(part) for part in re.findall(r'\d+', name))


def run(cmd, cwd=None):
    env = {key: value for key, value in os.environ.items() if key not in JVM_OPTION_VARIABLES}
    proc = subprocess.run(cmd, cwd=cwd, env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT)
    return proc.returncode, proc.stdout.decode('utf-8', 'replace')


def is_debug_dn(dn):
    parts = dn.strip().split(', ')
    return len(parts) == len(DEBUG_DN) and set(parts) == DEBUG_DN


def inside_git_work_tree(path):
    folder = path
    while True:
        if os.path.exists(os.path.join(folder, '.git')):
            return True
        parent = os.path.dirname(folder)
        if parent == folder:
            return False
        folder = parent


def sha256(path):
    digest = hashlib.sha256()
    with open(path, 'rb') as source:
        for block in iter(lambda: source.read(1 << 20), b''):
            digest.update(block)
    return digest.hexdigest()


class Tools:
    def __init__(self, build_tools):
        sdk = os.environ.get('ANDROID_HOME') or sys.exit('inspect_artifacts: set ANDROID_HOME')
        java_home = os.environ.get('JAVA_HOME') or '/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home'
        self.java = os.path.join(java_home, 'bin', 'java')
        code, version = run([self.java, '-version'])
        if code or ' version "17' not in version:
            sys.exit('inspect_artifacts: JAVA_HOME must be a JDK 17')
        self.java_version = next((line for line in version.splitlines() if ' version "' in line), '')
        root = os.path.join(sdk, 'build-tools')
        usable = [v for v in os.listdir(root) if all(os.path.exists(os.path.join(root, v, f))
                  for f in ('aapt2', 'zipalign', 'lib/apksigner.jar'))]
        usable = [v for v in usable if '-P <pagesize_kb>' in run([os.path.join(root, v, 'zipalign')])[1]]
        self.build_tools = build_tools or max(usable, key=version_key, default=None)
        if not self.build_tools or self.build_tools not in usable:
            sys.exit('inspect_artifacts: no build-tools with aapt2, apksigner and zipalign -P')
        bt = os.path.join(root, self.build_tools)
        self.aapt2 = os.path.join(bt, 'aapt2')
        self.zipalign = os.path.join(bt, 'zipalign')
        self.apksigner = [self.java, '-jar', os.path.join(bt, 'lib', 'apksigner.jar')]
        ndk_root = os.path.join(sdk, 'ndk')
        ndks = sorted(os.listdir(ndk_root), key=version_key) if os.path.isdir(ndk_root) else []
        readelf = []
        for ndk in reversed(ndks):  # newest first; skips stray files and partial installs
            prebuilt = os.path.join(ndk_root, ndk, 'toolchains', 'llvm', 'prebuilt')
            if os.path.isdir(prebuilt):
                readelf += [os.path.join(prebuilt, host, 'bin', 'llvm-readelf')
                            for host in sorted(os.listdir(prebuilt))]
        readelf = [path for path in readelf if os.access(path, os.X_OK)]
        if not readelf:
            sys.exit('inspect_artifacts: no NDK llvm-readelf under ANDROID_HOME/ndk')
        self.readelf = readelf[0]
        self.ndk = os.path.relpath(self.readelf, ndk_root).split(os.sep)[0]
        cache = os.path.join(os.environ.get('GRADLE_USER_HOME') or os.path.expanduser('~/.gradle'),
                             'caches', 'modules-2', 'files-2.1')
        self.classpath, self.bundletool_version = [], None
        for group, artifact in BUNDLETOOL:
            folder = os.path.join(cache, group, artifact)
            versions = [v for v in (os.listdir(folder) if os.path.isdir(folder) else [])
                        if 'android' not in v and os.path.isdir(os.path.join(folder, v))]
            jars = []
            for version in sorted(versions, key=version_key, reverse=True):
                for hashed in os.listdir(os.path.join(folder, version)):
                    jar = os.path.join(folder, version, hashed, '%s-%s.jar' % (artifact, version))
                    if os.path.isfile(jar):
                        jars.append((version, jar))
                if jars:
                    break
            if not jars:
                sys.exit('inspect_artifacts: %s:%s is not in the Gradle cache' % (group, artifact))
            self.classpath.append(jars[0][1])
            if artifact == 'bundletool':
                self.bundletool_version = jars[0][0]

    def bundletool(self, *args):
        return run([self.java, '-cp', os.pathsep.join(self.classpath),
                    'com.android.tools.build.bundletool.BundleToolMain'] + list(args))


class Node:
    def __init__(self, tag, indent=0):
        self.tag, self.indent, self.attrs, self.children = tag, indent, {}, []

    def child(self, tag):
        return next((c for c in self.children if c.tag == tag), Node(tag))


def parse_xmltree(text):
    """aapt2 dump xmltree output -> Node tree; android: attributes keep an 'android:' prefix."""
    root = Node('#root', -1)
    stack = [root]
    for line in text.splitlines():
        match = re.match(r'^(\s*)([EA]): (.*)$', line)
        if not match:
            continue
        indent, kind, rest = len(match.group(1)), match.group(2), match.group(3)
        while stack[-1].indent >= indent:
            stack.pop()
        if kind == 'E':
            node = Node(rest.split(' (line=')[0].strip(), indent)
            stack[-1].children.append(node)
            stack.append(node)
            continue
        name, _, value = rest.partition('=')
        name = re.sub(r'\(0x[0-9a-f]+\)$', '', name)
        if name.startswith(ANDROID + ':'):
            name = 'android:' + name[len(ANDROID) + 1:]
        quoted = re.match(r'^"(.*)"( \(Raw: ".*"\))?$', value)
        stack[-1].attrs[name] = quoted.group(1) if quoted else value
    return root


def from_element(element):
    node = Node(element.tag)
    for key, value in element.attrib.items():
        node.attrs[key.replace('{%s}' % ANDROID, 'android:')] = value
    node.children = [from_element(child) for child in element]
    return node


def manifest_facts(manifest, resolve):
    application = manifest.child('application')
    exported = {}
    for component in application.children:
        if component.tag not in COMPONENTS:
            continue
        flag = component.attrs.get('android:exported')
        has_filter = any(c.tag == 'intent-filter' for c in component.children)
        is_exported = flag == 'true' if flag is not None else (has_filter and component.tag != 'provider')
        if not is_exported:
            continue
        guard = component.attrs.get('android:permission')
        if component.tag == 'provider':
            guard = 'read=%s write=%s' % (component.attrs.get('android:readPermission', guard),
                                          component.attrs.get('android:writePermission', guard))
        exported[component.attrs.get('android:name')] = {
            'tag': component.tag, 'permission': guard,
            'enabled': resolve(component.attrs.get('android:enabled', 'true')),
        }
    sdk = manifest.child('uses-sdk')
    return {
        'package': manifest.attrs.get('package'),
        'versionCode': manifest.attrs.get('android:versionCode'),
        'versionName': manifest.attrs.get('android:versionName'),
        'minSdk': sdk.attrs.get('android:minSdkVersion'),
        'targetSdk': sdk.attrs.get('android:targetSdkVersion'),
        'permissions': sorted(c.attrs.get('android:name') for c in manifest.children
                              if c.tag in ('uses-permission', 'uses-permission-sdk-23', 'uses-permission-sdk-m')),
        'declaredPermissions': {c.attrs.get('android:name'): c.attrs.get('android:protectionLevel')
                                for c in manifest.children if c.tag == 'permission'},
        'application': {key: resolve(application.attrs.get('android:' + key))
                        for key in list(APPLICATION) + list(RECORDED_ONLY)},
        'exported': dict(sorted(exported.items())),
    }


def check_manifest(ins, label, facts, version_code, version_name):
    ins.expect(facts['package'] == PACKAGE, '%s package is %s' % (label, PACKAGE))
    ins.expect((facts['versionCode'], facts['versionName']) == (version_code, version_name),
               '%s version %s (%s), expected %s (%s)' % (label, facts['versionName'], facts['versionCode'],
                                                        version_name, version_code))
    ins.expect((facts['minSdk'], facts['targetSdk']) == (MIN_SDK, TARGET_SDK),
               '%s minSdk %s targetSdk %s' % (label, facts['minSdk'], facts['targetSdk']))
    ins.expect(set(facts['permissions']) == PERMISSIONS, '%s requests exactly the six permissions %s'
               % (label, sorted(set(facts['permissions']) ^ PERMISSIONS) or ''))
    declared = facts['declaredPermissions']
    ins.expect(list(declared) == [DECLARED_PERMISSION] and
               str(declared[DECLARED_PERMISSION]).lower() in ('signature', '2', '0x2', '0x00000002'),
               '%s declares only the signature-level %s' % (label, DECLARED_PERMISSION))
    for key, value in APPLICATION.items():
        actual = facts['application'][key]
        ok = actual in (None, 'false') if value is None else actual == value
        ins.expect(ok, '%s application %s=%s' % (label, key, actual))
    actual = {name: info['permission'] for name, info in facts['exported'].items()}
    ins.expect(actual == EXPORTED, '%s exports only the allowlisted components with their guards%s'
               % (label, '' if actual == EXPORTED else ': %s' % sorted(set(actual.items()) ^ set(EXPORTED.items()))))


def native_libraries(ins, label, archive, tools, prefix):
    found = []
    with zipfile.ZipFile(archive) as zf, tempfile.TemporaryDirectory() as tmp:
        report = []
        for info in zf.infolist():
            if not (info.filename.startswith(prefix) and info.filename.endswith('.so')):
                continue
            target = os.path.join(tmp, '%d.so' % len(found))
            with open(target, 'wb') as out:
                out.write(zf.read(info))
            code, text = run([tools.readelf, '-l', '--wide', target])
            aligns = [int(line.split()[-1], 16) for line in text.splitlines() if line.strip().startswith('LOAD')]
            report.append('== %s\n%s' % (info.filename, text.replace(target, info.filename)))
            ok = code == 0 and bool(aligns) and min(aligns) >= 0x4000
            found.append({'path': info.filename, 'stored': info.compress_type == zipfile.ZIP_STORED,
                          'loadAlignMin': hex(min(aligns)) if aligns else None})
            ins.expect(ok, '%s %s LOAD segments aligned to 16 KB or more' % (label, info.filename))
        ins.save('%s-readelf.txt' % label, '\n'.join(report))
    return found


def vcs_revision(zf, name):
    try:
        text = zf.read(name).decode('utf-8')
    except KeyError:
        return None
    match = re.search(r'revision:\s*"([0-9a-f]{40})"', text)
    return match.group(1) if match else None


def has_signing_block(path):
    with open(path, 'rb') as source:
        source.seek(0, 2)
        size = source.tell()
        source.seek(max(0, size - 65557))
        tail = source.read()
        eocd = tail.rfind(b'PK\x05\x06')
        central_directory = struct.unpack('<I', tail[eocd + 16:eocd + 20])[0]
        source.seek(max(0, central_directory - 16))
        return source.read(16) == b'APK Sig Block 42'


def signed(path):
    if has_signing_block(path):
        return True
    with zipfile.ZipFile(path) as zf:
        return any(n.startswith('META-INF/') and n.upper().endswith(('.RSA', '.DSA', '.EC')) for n in zf.namelist())


def verify_signature(ins, label, path, tools, qa=False):
    code, text = run(tools.apksigner + ['verify', '--print-certs', '-v', os.path.basename(path)],
                     cwd=os.path.dirname(path))
    kept = [line for line in text.splitlines() if re.match(
        r'^(Verifies|DOES NOT VERIFY|ERROR|WARNING|Verified using|Verified for|Number of signers)', line)
        or 'certificate SHA-256 digest' in line]
    ins.save('%s-apksigner.txt' % label, '\n'.join(kept) + '\n')
    ins.expect(code == 0, '%s signature verifies' % label)
    if qa:  # the DNs are checked here and never stored
        dns = re.findall(r'certificate DN: (.*)', text)
        ins.expect(re.search(r'^Number of signers: 1$', text, re.M) is not None and bool(dns) and
                   all(is_debug_dn(dn) for dn in dns), '%s has a single Android debug signer' % label)
    return {'schemes': [l for l in kept if l.startswith('Verified using') and l.endswith('true')],
            'certificateSha256': sorted({l.rsplit(': ', 1)[1] for l in kept if 'certificate SHA-256 digest' in l})}


def zipalign(ins, label, path, tools):
    code, text = run([tools.zipalign, '-c', '-P', '16', '-v', '4', os.path.basename(path)],
                     cwd=os.path.dirname(path))
    ins.save('%s-zipalign.txt' % label, text)
    ins.expect(code == 0, '%s zipalign -c -P 16 -v 4' % label)
    return code == 0


def read_varint(data, i):
    shift = value = 0
    while True:
        byte = data[i]
        i += 1
        value |= (byte & 0x7F) << shift
        if byte < 0x80:
            return value, i
        shift += 7


def proto_fields(data):
    i = 0
    while i < len(data):
        key, i = read_varint(data, i)
        field, wire = key >> 3, key & 7
        if wire == 0:
            value, i = read_varint(data, i)
        elif wire == 1:
            value, i = data[i:i + 8], i + 8
        elif wire == 2:
            length, i = read_varint(data, i)
            value, i = data[i:i + length], i + length
        elif wire == 5:
            value, i = data[i:i + 4], i + 4
        else:
            raise ValueError('unsupported protobuf wire type %d' % wire)
        yield field, wire, value


def bundle_dependencies(data):
    """AppDependencies.library[].maven_library -> 'group:module:version' strings."""
    coordinates = set()
    for field, wire, library in proto_fields(data):
        if field != 1 or wire != 2:
            continue
        for lib_field, lib_wire, maven in proto_fields(library):
            if lib_field == 1 and lib_wire == 2:
                parts = {f: v.decode('utf-8') for f, w, v in proto_fields(maven) if w == 2}
                coordinates.add('%s:%s:%s' % (parts.get(1, ''), parts.get(2, ''), parts.get(5, '')))
    return coordinates


def expected_dependencies(path):
    """A Gradle 'dependencies' report, a group/module/version TSV, or group:module:version lines."""
    text = open(path, encoding='utf-8').read()
    found = {}
    if re.search(r'^[| ]*[+\\]--- ', text, re.M):
        for line in text.splitlines():
            match = re.match(r'^[| ]*[+\\]--- (.+)$', line)
            if not match:
                continue
            body = match.group(1).strip()
            if body.endswith('(c)') or body.endswith('(n)') or body.startswith('project '):
                continue
            body = re.sub(r' \(\*\)$', '', body)
            left, _, resolved = body.partition(' -> ')
            parts = left.strip().split(':')
            if len(parts) < 2:
                continue
            version = resolved.strip() if resolved else (parts[2] if len(parts) > 2 else '')
            found[(parts[0], parts[1])] = re.sub(r' \(.\)$', '', version)
    else:
        for line in text.splitlines():
            line = line.strip()
            if not line or line.startswith('#') or line.lower().startswith('group\t'):
                continue
            group, module, version = (line.split('\t') if '\t' in line else line.split(':'))[:3]
            found[(group, module)] = version
    return {'%s:%s:%s' % (g, m, v) for (g, m), v in found.items()}


def inspect_apk(ins, path, tools, args):
    label = 'apk'
    folder, name = os.path.dirname(path), os.path.basename(path)
    code, badging = run([tools.aapt2, 'dump', 'badging', name], cwd=folder)
    ins.save('apk-badging.txt', badging)
    ins.expect(code == 0, 'aapt2 dump badging')
    code, permissions = run([tools.aapt2, 'dump', 'permissions', name], cwd=folder)
    ins.save('apk-permissions.txt', permissions)
    listed = set(re.findall(r"^uses-permission(?:-sdk-23)?: name='([^']+)'", permissions, re.M))
    ins.expect(code == 0 and listed == PERMISSIONS, 'aapt2 dump permissions lists exactly the six permissions')
    code, resources = run([tools.aapt2, 'dump', 'resources', name], cwd=folder)
    ins.save('apk-resources.txt', resources)
    names, files = {}, {}
    current = None
    for line in resources.splitlines():
        match = re.match(r'^\s*resource (0x[0-9a-f]{8}) (\S+)', line)
        if match:
            current = match.group(2)
            names['@' + match.group(1)] = '@' + current
            continue
        match = re.match(r'^\s*\(\) \(file\) (\S+) type=XML', line)
        if match and current:
            files[current] = match.group(1)
    code, xmltree = run([tools.aapt2, 'dump', 'xmltree', '--file', 'AndroidManifest.xml', name], cwd=folder)
    ins.save('apk-manifest-xmltree.txt', xmltree)
    manifest = parse_xmltree(xmltree).child('manifest')
    facts = manifest_facts(manifest, lambda value: names.get(value, value))
    check_manifest(ins, label, facts, args.expect_version_code, args.expect_version_name)

    rules_file = files.get('xml/data_extraction_rules')
    code, rules_text = run([tools.aapt2, 'dump', 'xmltree', '--file', rules_file or '-', name], cwd=folder)
    ins.save('apk-data_extraction_rules.txt', rules_text)
    rules = parse_xmltree(rules_text).child('data-extraction-rules')
    sections = {}
    for section in rules.children:
        sections[section.tag] = {
            'attributes': section.attrs,
            'exclude': sorted((c.attrs.get('domain'), c.attrs.get('path')) for c in section.children if c.tag == 'exclude'),
            'include': sorted((c.attrs.get('domain'), c.attrs.get('path')) for c in section.children if c.tag == 'include'),
        }
    ins.expect(set(sections) == {'cloud-backup', 'device-transfer'}, 'backup rules have cloud-backup and device-transfer')
    for section_name, section in sorted(sections.items()):
        missing = BACKUP_EXCLUDES - set(section['exclude'])
        ins.expect(not missing and not section['include'],
                   'backup rules %s exclude every health-data store, no includes %s' % (section_name, sorted(missing) or ''))
    ins.expect(sections.get('cloud-backup', {}).get('attributes', {}).get('disableIfNoEncryptionCapabilities') == 'true',
               'cloud-backup requires end-to-end encryption')
    network_file = files.get('xml/network_security_config')
    code, network_text = run([tools.aapt2, 'dump', 'xmltree', '--file', network_file or '-', name], cwd=folder)
    ins.save('apk-network_security_config.txt', network_text)
    cleartext = re.findall(r'cleartextTrafficPermitted(?:\(0x[0-9a-f]+\))?=(\w+)', network_text)
    ins.expect(bool(cleartext) and set(cleartext) == {'false'}, 'network security config permits no cleartext')

    with zipfile.ZipFile(path) as zf:
        revision = vcs_revision(zf, APK_VCS)
    is_signed = signed(path)
    result = {
        'manifest': facts,
        'backupRules': sections,
        'vcsRevision': revision,
        'signature': verify_signature(ins, label, path, tools) if is_signed else 'unsigned',
        'zipalign16k': zipalign(ins, label, path, tools),
        'nativeLibraries': native_libraries(ins, label, path, tools, 'lib/'),
    }
    nativecode = re.search(r"^native-code: (.*)$", badging, re.M)
    result['nativeCode'] = re.findall(r"'([^']+)'", nativecode.group(1)) if nativecode else []
    return result


def inspect_aab(ins, path, tools, args, mapping):
    label = 'aab'
    code, xml_text = tools.bundletool('dump', 'manifest', '--bundle', path)
    ins.save('aab-manifest.xml', xml_text)
    ins.expect(code == 0, 'bundletool dump manifest')
    facts = manifest_facts(from_element(ET.fromstring(xml_text[xml_text.index('<'):])) if code == 0
                           else Node('manifest'), lambda value: value)
    check_manifest(ins, label, facts, args.expect_version_code, args.expect_version_name)
    with zipfile.ZipFile(path) as zf:
        names = set(zf.namelist())
        revision = vcs_revision(zf, AAB_VCS)
        signatures = sorted(name for name in names if JAR_SIGNATURE.match(name))
        signatures += ['APK Signing Block'] if has_signing_block(path) else []
        ins.expect(not signatures, 'AAB is unsigned (the owner signs the store upload) %s' % (signatures or ''))
        ins.expect(AAB_DEPENDENCIES in names, 'AAB carries BUNDLE-METADATA dependency info')
        dependencies = bundle_dependencies(zf.read(AAB_DEPENDENCIES)) if AAB_DEPENDENCIES in names else set()
        r8 = json.loads(zf.read(AAB_R8)) if AAB_R8 in names else None
        mapping_sha = hashlib.sha256(zf.read(AAB_MAPPING)).hexdigest() if AAB_MAPPING in names else None
    ins.save('aab-dependencies.txt', '\n'.join(sorted(dependencies)) + '\n')
    if r8 is not None:
        ins.save('aab-r8.json', json.dumps(r8, indent=2, sort_keys=True))
    ins.expect(r8 is not None and r8.get('options', {}).get('isShrinkingEnabled') is True, 'R8 shrinking enabled')
    if mapping:
        ins.expect(mapping_sha == sha256(mapping), 'AAB mapping equals artifacts/mapping.txt')
    return {
        'manifest': facts,
        'vcsRevision': revision,
        'signed': bool(signatures),
        'dependencyCount': len(dependencies),
        'r8': {key: (r8 or {}).get(key) for key in ('version', 'compilationMode')} if r8 else None,
        'r8Options': (r8 or {}).get('options'),
        'mappingSha256': mapping_sha,
        'nativeLibraries': native_libraries(ins, label, path, tools, 'base/lib/'),
    }, dependencies


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--candidate', help="build_candidate.sh's output folder")
    parser.add_argument('--apk')
    parser.add_argument('--aab')
    parser.add_argument('--qa-apk', action='append', default=[])
    parser.add_argument('--mapping')
    parser.add_argument('--evidence', required=True)
    parser.add_argument('--expect-commit')
    parser.add_argument('--expect-deps')
    parser.add_argument('--expect-version-code', default='2')
    parser.add_argument('--expect-version-name', default='1.1.0')
    parser.add_argument('--build-tools', help='build-tools version (default: newest with zipalign -P)')
    args = parser.parse_args()

    def candidate_file(*parts):
        path = os.path.join(args.candidate, *parts) if args.candidate else None
        return path if path and os.path.isfile(path) else None

    apk = args.apk or candidate_file('artifacts', 'app-release-unsigned.apk')
    aab = args.aab or candidate_file('artifacts', 'app-release.aab')
    mapping = args.mapping or candidate_file('artifacts', 'mapping.txt')
    qa_apks = list(args.qa_apk)
    if args.candidate and os.path.isdir(os.path.join(args.candidate, 'qa-only')):
        qa_folder = os.path.join(args.candidate, 'qa-only')
        qa_apks += [os.path.join(qa_folder, n) for n in sorted(os.listdir(qa_folder)) if n.endswith('.apk')]
    if not apk or not aab:
        sys.exit('inspect_artifacts: need the release APK and AAB (--candidate, or --apk and --aab)')
    apk, aab = os.path.abspath(apk), os.path.abspath(aab)
    if args.candidate and not (args.expect_commit and args.expect_deps):
        sys.exit('inspect_artifacts: --candidate needs --expect-commit <full commit SHA> and --expect-deps <list>')
    args.expect_commit = (args.expect_commit or '').lower() or None
    if args.expect_commit and not re.match(r'^[0-9a-f]{40}$', args.expect_commit):
        sys.exit('inspect_artifacts: --expect-commit needs the full 40-character commit SHA')
    evidence = os.path.abspath(args.evidence)
    if os.path.exists(evidence) and (not os.path.isdir(evidence) or os.listdir(evidence)):
        sys.exit('inspect_artifacts: --evidence must be a new or empty folder')
    if inside_git_work_tree(evidence):
        sys.exit('inspect_artifacts: --evidence must be outside any git work tree')

    ins = Inspection(evidence)
    tools = Tools(args.build_tools)
    artifacts = {}
    for path in [apk, aab] + qa_apks + ([mapping] if mapping else []):
        artifacts[os.path.basename(path)] = {'sha256': sha256(path), 'bytes': os.path.getsize(path)}
    sums = candidate_file('artifacts', 'SHA256SUMS')
    if args.candidate:
        ins.expect(sums is not None, 'artifacts/SHA256SUMS is present')
    if sums:
        recorded = dict(reversed(line.split(None, 1)) for line in open(sums).read().splitlines() if line.strip())
        for name in (os.path.basename(apk), os.path.basename(aab)):
            ins.expect(recorded.get(name, '').strip() == artifacts[name]['sha256'] if name in recorded
                       else False, '%s hash matches artifacts/SHA256SUMS' % name)
    build_record = None
    if args.candidate:
        path = candidate_file('build-record.txt')
        lines = open(path, encoding='utf-8').read().splitlines() if path else []
        commit = next((line[len('commit: '):] for line in lines if line.startswith('commit: ')), None)
        mode = next((line[len('mode: '):] for line in lines if line.startswith('mode: ')), None)
        result = lines[-1] if lines else 'missing'
        ins.expect(result == PASSED, 'build record ends with a passing result (%s)' % result)
        ins.expect(mode == 'full', 'build record is a full run with tests, lint and Kover (mode: %s)' % mode)
        ins.expect(commit == args.expect_commit, 'build record commit matches --expect-commit')
        build_record = {'commit': commit, 'mode': mode, 'result': result}

    apk_result = inspect_apk(ins, apk, tools, args)
    ins.expect(apk_result['signature'] == 'unsigned', 'release APK is unsigned')
    aab_result, dependencies = inspect_aab(ins, aab, tools, args, mapping)
    ins.expect(apk_result['manifest'] == aab_result['manifest'], 'APK and AAB manifests record the same facts')
    for label, revision in (('APK', apk_result['vcsRevision']), ('AAB', aab_result['vcsRevision'])):
        ins.expect(revision is not None, '%s embeds a VCS revision (%s)' % (label, revision))
        if args.expect_commit:
            ins.expect(revision == args.expect_commit, '%s revision matches --expect-commit' % label)
    ins.expect(len(dependencies) > 0, 'AAB dependency list is not empty (%d)' % len(dependencies))
    if args.expect_deps:
        expected = expected_dependencies(args.expect_deps)
        missing, extra = sorted(expected - dependencies), sorted(dependencies - expected)
        ins.save('dependencies-diff.txt', 'expected: %d, in AAB: %d\n' % (len(expected), len(dependencies)) +
                 ''.join('- %s\n' % d for d in missing) + ''.join('+ %s\n' % d for d in extra))
        ins.expect(not missing and not extra, 'AAB dependencies equal the expected list (%d; -%d +%d)'
                   % (len(expected), len(missing), len(extra)))

    qa_results = []
    for index, qa in enumerate(qa_apks):
        label = 'qa%d' % (index + 1)
        ins.expect(signed(qa), '%s %s is signed' % (label, os.path.basename(qa)))
        result = {'file': os.path.basename(qa), 'signature': verify_signature(ins, label, qa, tools, qa=True),
                  'zipalign16k': zipalign(ins, label, qa, tools)}
        with zipfile.ZipFile(apk) as release, zipfile.ZipFile(qa) as copy:
            def entries(zf):
                return {i.filename: i.CRC for i in zf.infolist() if not re.match(
                    r'^META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)$', i.filename, re.I)}
            ins.expect(entries(release) == entries(copy), '%s has the release APK contents' % label)
        qa_results.append(result)

    with open(os.path.join(ins.evidence, 'SHA256SUMS'), 'w') as out:
        out.writelines('%s  %s\n' % (info['sha256'], name) for name, info in sorted(artifacts.items()))
    inventory = {
        'generated_utc': datetime.datetime.now(datetime.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ'),
        'tools': {'build_tools': tools.build_tools, 'ndk': tools.ndk, 'bundletool': tools.bundletool_version,
                  'java': tools.java_version},
        'artifacts': artifacts,
        'buildRecord': build_record,
        'apk': apk_result,
        'aab': aab_result,
        'qa_only': qa_results,
        'expectations': {'checked': ins.checks, 'failed': ins.failures},
    }
    with open(os.path.join(ins.evidence, 'inventory.json'), 'w') as out:
        json.dump(inventory, out, indent=2, sort_keys=True)
        out.write('\n')
    print('\n%d checks, %d failed. Evidence: inventory.json, SHA256SUMS, raw/' % (ins.checks, len(ins.failures)))
    return 1 if ins.failures else 0


if __name__ == '__main__':
    sys.exit(main())
