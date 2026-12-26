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
    st, rel = call("GET", "/repos/%s/releases/tags/v1.0" % full)
    if st == 404:
        st, rel = call("POST", "/repos/%s/releases" % full, {
            "tag_name": "v1.0",
            "target_commitish": "main",
            "name": "APEX DRIVE 1.0 — أول إصدار",
            "body": "## APEX DRIVE 1.0\n\nلعبة سباق أندرويد أصلية: Java + OpenGL ES 3.0، بدون محرك ألعاب.\n\n"
                    "### التثبيت\n"
                    "1. نزّل `APEX-DRIVE.apk` من الأسفل.\n"
                    "2. افتح الملف على الهاتف واسمح بالتثبيت من مصادر غير معروفة.\n"
                    "3. أندرويد 7.0+ مع دعم OpenGL ES 3.0، شاشة أفقية.\n\n"
                    "### ما في هذا الإصدار\n"
                    "- فيزياء رباعي عجلات 600 هرتز: انزلاق، دائرة احتكاك، نقل حمل، تفاضل محدود، ABS/TCS/ESP\n"
                    "- ثلاثة مجسمات glTF واقعية (~110 آلاف مثلث لكل سيارة) مع شيدر PBR ومُحمِّل مكتوب يدوياً\n"
                    "- حلبة إجرائية 4.55 كم بغروب وضباب وجبال، 5 منافسين ذكاء اصطناعي\n"
                    "- أنماط: سباق، ضد الساعة، درِفت — وواجهة عربية كاملة وصوت محرك مُصنَّع\n"
                    "- التحقق: 24/24 فحصاً لحلقة اللعبة، 0-100 في 6.07 ث، فرملة 100-0 في 31.8 م\n\n"
                    "المجسمات: vinish.dev، رخصة CC BY 4.0. الكود: MIT.",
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
