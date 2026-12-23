خادم Ktor مستقل يتطلب JDK 17.

1. انسخ `.env.example` إلى `.env`، ثم أضف مفتاح API صالحاً في `AI_API_KEY`.
2. من هذا المجلد شغّل الخادم:

   ```bash
   cp .env.example .env
   # حرّر .env وأضف المفتاح الذي حصلت عليه من مزودك
   set -a
   . ./.env
   set +a
   ./gradlew run
   ```

على Windows PowerShell، عيّن المتغيرات في الجلسة قبل التشغيل:

```powershell
$env:AI_API_KEY = "مفتاحك"
$env:AI_BASE_URL = "https://api.openai.com/v1"
$env:AI_MODEL = "gpt-4o-mini"
.\gradlew.bat run
```

اختياري: غيّر `AI_BASE_URL` و`AI_MODEL` لاستخدام مزود متوافق مع OpenAI Chat Completions. شغّل الاختبارات باستخدام `./gradlew test`.

لا ترفع ملف `.env` أو تضع المفتاح في التطبيق أو المستودع. يتجاهل Git ملف `.env` محلياً؛ لا يقدّم المشروع مفتاحاً تلقائياً، وتظل واجهة المحادثة غير متاحة حتى ضبط `AI_API_KEY`.
