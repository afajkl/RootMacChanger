#!/data/data/com.termux/files/usr/bin/bash
set -e

REPO="afajkl/RootMacChanger"
BRANCH="main"

# 1. تنظيف .git العالق في ~ إذا كان موجوداً
rm -rf "$HOME/.git"

# 2. دفع التغييرات إن وُجدت، وإلا إطلاق workflow_dispatch
if ! git diff --quiet || ! git diff --cached --quiet || [ -n "$(git status --porcelain)" ]; then
  git add -A
  git commit -m "Trigger APK build workflow"
  git push origin "$BRANCH"
else
  # محاولة تشغيل الـ workflow يدوياً عبر GitHub CLI أو API إذا توفر token
  if command -v gh >/dev/null 2>&1 && gh auth status >/dev/null 2>&1; then
    gh workflow run build.yml -R "$REPO" --ref "$BRANCH"
  else
    TOKEN=$(grep -oP 'https://[^:]+:\K[^@]+' "$HOME/.git-credentials" 2>/dev/null | head -n 1)
    if [ -n "$TOKEN" ]; then
      curl -s -X POST \
        -H "Authorization: token $TOKEN" \
        -H "Accept: application/vnd.github+json" \
        "https://api.github.com/repos/$REPO/actions/workflows/build.yml/dispatches" \
        -d "{\"ref\":\"$BRANCH\"}" >/dev/null
    else
      echo "لا توجد تغييرات جديدة ولا يوجد توكن مخزن لتشغيل workflow_dispatch تلقائياً."
      echo "شغّل الـ Workflow من صفحة Actions أو أضف تعديلاً بسيطاً ثم ادفعه."
    fi
  fi
fi

sleep 4

# 3. مراقبة حالة آخر تشغيل حتى الانتهاء
echo "جاري مراقبة حالة البناء على $REPO ..."
while true; do
  RUN_JSON=$(curl -s "https://api.github.com/repos/$REPO/actions/runs?branch=$BRANCH&per_page=1")
  STATUS=$(echo "$RUN_JSON" | grep -oP '"status":\s*"\K[^"]+' | head -n 1)
  CONCLUSION=$(echo "$RUN_JSON" | grep -oP '"conclusion":\s*"\K[^"]+' | head -n 1)
  RUN_URL=$(echo "$RUN_JSON" | grep -oP '"html_url":\s*"\K[^"]+' | head -n 1)
  RUN_ID=$(echo "$RUN_JSON" | grep -oP '"id":\s*\K[0-9]+' | head -n 1)

  echo "[$(date +%H:%M:%S)] Status: ${STATUS:-unknown} | Conclusion: ${CONCLUSION:-none}"

  if [ "$STATUS" = "completed" ]; then
    echo "رابط التشغيل: $RUN_URL"
    if [ "$CONCLUSION" = "success" ]; then
      echo "نجح البناء! محاولة تحميل APK إلى Download..."
      mkdir -p /storage/emulated/0/Download
      if curl -fL -o /storage/emulated/0/Download/MacChangerRoot.apk \
        "https://github.com/$REPO/releases/download/latest-apk/app-debug.apk" 2>/dev/null; then
        echo "تم تحميل /storage/emulated/0/Download/MacChangerRoot.apk بنجاح."
        su -c "pm install -r /storage/emulated/0/Download/MacChangerRoot.apk" || true
      else
        echo "البناء نجح. إذا لم يُنشر Release بعد، تحقق من Artifacts في: $RUN_URL"
        curl -s "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/artifacts" | grep -E '"name"|"archive_download_url"' || true
      fi
    else
      echo "فشل البناء (Conclusion: $CONCLUSION). راجع السجل في: $RUN_URL"
      curl -s "https://api.github.com/repos/$REPO/actions/jobs?per_page=5" 2>/dev/null | grep -E '"name"|"conclusion"' | head -n 12 || true
    fi
    break
  fi

  sleep 10
done
