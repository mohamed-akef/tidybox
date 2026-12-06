"""Check network isolation in the merged manifest extracted from the APK."""
import sys
from xml.etree import ElementTree

ANDROID = "{http://schemas.android.com/apk/res/android}"
INTERNET = "android.permission.INTERNET"

manifest = ElementTree.parse(sys.stdin).getroot()
application = manifest.find("application")
if application is None:
    sys.exit("APK manifest has no application")

package = manifest.attrib["package"]
download_process = ":model_download"
processes = application.findall("./processes/process")
default_process = next((node for node in processes if node.get(ANDROID + "process", package) == package), None)
if default_process is None or not any(
    node.get(ANDROID + "name") == INTERNET for node in default_process.findall("deny-permission")
):
    sys.exit("The default app process must deny direct internet access")
permissions = [node for node in application.iter("allow-permission") if node.get(ANDROID + "name") == INTERNET]
download_policy = next((node for node in processes if node.get(ANDROID + "process") == download_process), None)
if len(permissions) != 1 or download_policy is None or permissions[0] not in download_policy.findall("allow-permission"):
    sys.exit("Only the download broker process may allow direct internet access")
providers = []
for node in application.iter():
    if node.tag == "process" or node.get(ANDROID + "process", package) == package:
        continue
    if (node.tag == "provider" and node.get(ANDROID + "process") == download_process
        and node.get(ANDROID + "name") == f"{package}.GemmaDownloadProvider"
        and node.get(ANDROID + "authorities") == f"{package}.gemma-download"
        and node.get(ANDROID + "exported") == "false"
        and node.get(ANDROID + "grantUriPermissions", "false") == "false"):
        providers.append(node)
        continue
    sys.exit(f"Unexpected separate process on {node.tag} {node.get(ANDROID + 'name')}")
if len(processes) != 2 or len(providers) != 1:
    sys.exit("The private download provider must be the only component outside the inbox process")
if application.get(ANDROID + "usesCleartextTraffic") != "false":
    sys.exit("Model downloads must forbid cleartext HTTP")
print("The inbox process denies internet access. Only the private download broker can access Download Manager.")
