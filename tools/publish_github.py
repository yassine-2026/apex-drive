"""نشر المستودع على GitHub وإنشاء Release مع ملف APK.

الاستخدام:
    GH_TOKEN=ghp_xxx python3 tools/publish_github.py [اسم_المستودع] [public|private]

يفعل: يتحقق من الحساب → ينشئ المستودع إن لم يوجد → يدفع الفرع main →
ينشئ وسم v1.0 وإصداراً باسمه → يرفع APEX-DRIVE.apk كملف مرفق.
"""
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request

API = "https://api.github.com"
TOKEN = os.environ.get("GH_TOKEN", "").strip()
REPO = (sys.argv[1] if len(sys.argv) > 1 else "apex-drive").strip()
VISIBILITY = (sys.argv[2] if len(sys.argv) > 2 else "public").strip()
TAG = (sys.argv[3] if len(sys.argv) > 3 else "v1.0").strip()
TITLE = (sys.argv[4] if len(sys.argv) > 4 else "APEX DRIVE " + TAG).strip()
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
APK = os.path.join(ROOT, "APEX-DRIVE.apk")


def call(method, path, data=None, raw=None, ctype="application/json"):
    url = path if path.startswith("http") else API + path
    body = None
    if data is not None:
        body = json.dumps(data).encode()
    if raw is not None:
        body = raw
    req = urllib.request.Request(url, data=body, method=method, headers={
        "Authorization": "Bearer " + TOKEN,
        "Accept": "application/vnd.github+json",
        "User-Agent": "apex-drive-publisher",
        "Content-Type": ctype,
    })
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            txt = r.read().decode()
            return r.status, (json.loads(txt) if txt.strip().startswith(("{", "[")) else txt)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()


def main():
    if not TOKEN:
        print("خطأ: لم يُحدَّد GH_TOKEN")
        return 1
    st, user = call("GET", "/user")
    if st != 200:
        print("فشل التحقق من الرمز:", st, user)
        return 1
    login = user["login"]
    print("الحساب:", login)

    st, repo = call("GET", "/repos/%s/%s" % (login, REPO))
    if st == 404:
        st, repo = call("POST", "/user/repos", {
            "name": REPO,
            "description": "APEX DRIVE — native Android racing game (Java + OpenGL ES 3.0), "
                           "4-wheel physics, glTF car models, procedural circuit.",
            "homepage": "",
            "private": VISIBILITY == "private",
            "has_issues": True,
            "has_wiki": False,
        })
        print("إنشاء المستودع:", st)
        if st not in (200, 201):
            print(repo)
            return 1
    else:
        print("المستودع موجود مسبقاً")
    full = repo["full_name"]
    html = repo["html_url"]

    # --- الدفع
    remote = "https://x-access-token:%s@github.com/%s.git" % (TOKEN, full)
    subprocess.run(["git", "-C", ROOT, "remote", "remove", "origin"], capture_output=True)
    subprocess.run(["git", "-C", ROOT, "remote", "add", "origin", remote], check=True)
    subprocess.run(["git", "-C", ROOT, "branch", "-M", "main"], capture_output=True)
    p = subprocess.run(["git", "-C", ROOT, "push", "-u", "origin", "main", "--force"],
                       capture_output=True, text=True)
    print("الدفع:", "تم" if p.returncode == 0 else "فشل")
    if p.returncode != 0:
        print(p.stderr[-800:])
        return 1

    # --- إزالة الرمز من إعدادات git
    subprocess.run(["git", "-C", ROOT, "remote", "set-url", "origin",
                    "https://github.com/%s.git" % full], capture_output=True)

    # --- الإصدار
    st, rel = call("GET", "/repos/%s/releases/tags/%s" % (full, TAG))
    if st == 404:
        st, rel = call("POST", "/repos/%s/releases" % full, {
            "tag_name": TAG,
            "target_commitish": "main",
            "name": TITLE,
            "body": "## " + TITLE + "\n\n"
                    "لعبة سباق أندرويد أصلية: Java + OpenGL ES 3.0، بدون محرك ألعاب وبدون WebView.\n\n"
                    "### التثبيت\n"
                    "1. نزّل `APEX-DRIVE.apk` من الأسفل.\n"
                    "2. افتح الملف على الهاتف واسمح بالتثبيت من مصادر غير معروفة.\n"
                    "3. أندرويد 7.0+ مع دعم OpenGL ES 3.0، شاشة أفقية.\n\n"
                    "### الجديد في 2.0\n"
                    "- **خريطة حقيقية**: تضاريس من بيانات ارتفاع حقيقية (DEM) لوادي فاسا في الدولوميت (46.54788N, 11.66800E)\n"
                    "- **1,949,096 مثلث**: تضاريس قريبة 2.1 م + أفق حقيقي حتى 4.8 كم + أسفلت نصفي ملموس\n"
                    "- **نسخ حقيقية CC0** من Poly Haven: أسفلت، أعشاب، صخور + سماء HDRI حقيقية يقاس منها اتجاه الشمس\n"
                    "- **ظلال وإضاءة بيئية محسوبة مسبقاً** في خريطة الارتفاع (بدون تكلفة أثناء اللعب)\n"
                    "- **أصوات حقيقية 100%**: محركات مسجّلة (Cupra León / Cayman GT4 / Huracán Performante) بطبقتين\n"
                    "  حسب الحمل وتغيير سرعة تبعاً للدوران + صرير إطارات مسجّل للدريفت + اصطدام مسجّل\n"
                    "- فيزياء تقرأ ملف ميل الطريق الحقيقي (أقصى ميل 9.3%، فرق أقصى 0.19 م عن سطح الأرض)\n\n"
                    "### التحقق\n"
                    "- اختبارات JVM: الفيزياء، حلقة اللعبة 24/24، محمّل glTF، خلاّط الصوت، ملف الطريق — كلها ناجحة\n"
                    "- 0-100 في 6.07 ث · فرملة 100-0 في 31.8 م · تماسك 1.10 g · لفّات الذكاء الاصطناعي 114-119 ث\n\n"
                    "التراخيص: الكود MIT · السيارات vinish.dev (CC BY 4.0) · الأصوات Wikimedia Commons (CC BY 3.0) و OpenGameArt (CC BY 3.0/CC0) · "
                    "النسخ والسماء Poly Haven (CC0) · التضاريس من بيانات ارتفاع مفتوحة.",
            "draft": False,
            "prerelease": False,
        })
        print("إنشاء الإصدار:", st)
        if st not in (200, 201):
            print(rel)
            return 1
    else:
        print("الإصدار موجود مسبقاً")

    # --- رفع الـ APK
    if os.path.exists(APK):
        with open(APK, "rb") as f:
            blob = f.read()
        up = "https://uploads.github.com/repos/%s/releases/%d/assets?name=APEX-DRIVE.apk" % (full, rel["id"])
        st, asset = call("POST", up, raw=blob, ctype="application/vnd.android.package-archive")
        print("رفع الـ APK:", st, (asset.get("browser_download_url") if isinstance(asset, dict) else asset))
    print("\nالمستودع:", html)
    print("الإصدارات:", html + "/releases")
    return 0


if __name__ == "__main__":
    sys.exit(main())
