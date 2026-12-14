"""Ajuste le Gradle généré par `flutter create` (lancé par le workflow).

ota_update exige le « core library desugaring » dans le module app.
"""
import pathlib
import re
import sys

app = pathlib.Path(__file__).resolve().parent.parent / "android" / "app"
kts = app / "build.gradle.kts"
groovy = app / "build.gradle"
path = kts if kts.exists() else groovy
src = path.read_text()

if "coreLibraryDesugaring" in src:
    print(f"{path.name} : déjà configuré")
    sys.exit(0)

if path == kts:
    flag = "isCoreLibraryDesugaringEnabled = true"
    dep = 'coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")'
else:
    flag = "coreLibraryDesugaringEnabled true"
    dep = "coreLibraryDesugaring 'com.android.tools:desugar_jdk_libs:2.1.4'"

src, n = re.subn(r"compileOptions\s*\{", "compileOptions {\n        " + flag, src, count=1)
if n == 0:
    src = re.sub(r"android\s*\{", "android {\n    compileOptions {\n        " + flag + "\n    }", src, count=1)
src = src.rstrip() + "\n\ndependencies {\n    " + dep + "\n}\n"
path.write_text(src)
print(f"{path.name} : desugaring activé")
