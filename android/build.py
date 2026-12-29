"""Builds gear-display.apk on Windows with the plain Android command-line tools (no Gradle).

Usage: python build.py <jdk folder> <build-tools folder> <android.jar>

Set the environment variable GEAR_KEY_PASSWORD first. The first run makes a signing key with that password
in android/signing.jks. Never publish the key. Android only installs an update signed with the same key as
the installed app, so an app you build yourself cannot update the released one.
"""
import os, shutil, subprocess, sys, zipfile
from pathlib import Path

if len(sys.argv) != 4 or not os.environ.get("GEAR_KEY_PASSWORD"):
    sys.exit(__doc__)
jdk, tools, platform = (Path(a).resolve() for a in sys.argv[1:4])
here = Path(__file__).resolve().parent
out, key = here / "build", here / "signing.jks"
java = jdk / "bin/java.exe"

def run(*cmd):
    subprocess.run([str(c) for c in cmd], check=True)

shutil.rmtree(out, ignore_errors=True)
(out / "classes").mkdir(parents=True)

run(tools / "aapt2.exe", "compile", "--dir", here / "res", "-o", out / "res.zip")
run(tools / "aapt2.exe", "link", "-I", platform, "--manifest", here / "AndroidManifest.xml",
    "--java", out / "gen", "-0", "wav", "-o", out / "base.apk", out / "res.zip")
run(jdk / "bin/javac.exe", "-Xlint:-options", "-source", "8", "-target", "8", "-encoding", "UTF-8",
    "-bootclasspath", f"{platform};{tools / 'core-lambda-stubs.jar'}", "-d", out / "classes",
    *here.glob("src/**/*.java"), *out.glob("gen/**/*.java"))
run(java, "-cp", tools / "lib/d8.jar", "com.android.tools.r8.D8", "--release", "--min-api", "26",
    "--lib", platform, "--output", out, *(out / "classes").rglob("*.class"))
with zipfile.ZipFile(out / "base.apk", "a", zipfile.ZIP_DEFLATED) as apk:
    apk.write(out / "classes.dex", "classes.dex")
run(tools / "zipalign.exe", "-f", "4", out / "base.apk", out / "aligned.apk")
if not key.exists():
    run(jdk / "bin/keytool.exe", "-genkeypair", "-keystore", key, "-storepass:env", "GEAR_KEY_PASSWORD",
        "-alias", "gear", "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000", "-dname", "CN=Gear Display")
apk = here.parent / "gear-display.apk"
signer = (java, "-jar", tools / "lib/apksigner.jar")
run(*signer, "sign", "--ks", key, "--ks-pass", "env:GEAR_KEY_PASSWORD", "--out", apk, out / "aligned.apk")
run(*signer, "verify", "--verbose", apk)
print("Built", apk)
