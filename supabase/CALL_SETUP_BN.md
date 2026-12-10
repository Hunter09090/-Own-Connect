# Own Connect call setup (বাংলা)

## একবারের Supabase database setup
1. Supabase Dashboard খুলুন: https://supabase.com/dashboard/project/zddvxjkifckwspychash/sql/new
2. এই repository-র `supabase/migrations/020_call_push_tokens.sql` ফাইলের সম্পূর্ণ SQL কপি করে SQL Editor-এ Run করুন।
3. সফল হলে Android app-এ লগইন করলে FCM device token নিজে থেকে register হবে।

## Background incoming-call push চালু করা
এই repository-তে `.github/workflows/deploy-call-push.yml` workflow রয়েছে। এটি Supabase Edge Function deploy করে এবং Firebase service account secret Supabase-এ সেট করে।

### Firebase service account JSON
1. Firebase Console → Own Connect project → Project settings → Service accounts.
2. Generate new private key চাপুন; JSON ফাইলটি নিরাপদে রাখুন।
3. JSON ফাইলের সম্পূর্ণ content GitHub repository-র Settings → Secrets and variables → Actions → New repository secret-এ যোগ করুন:
   - Name: `FIREBASE_SERVICE_ACCOUNT`
   - Secret: JSON ফাইলের সম্পূর্ণ content

### Supabase access token
1. https://supabase.com/dashboard/account/tokens খুলুন।
2. একটি personal access token তৈরি করুন।
3. GitHub Actions secrets-এ আরেকটি secret যোগ করুন:
   - Name: `SUPABASE_ACCESS_TOKEN`
   - Secret: Supabase personal access token

### TURN relay (ভিডিও/অডিও কলের নির্ভরযোগ্যতা)
1. https://dashboard.metered.ca/ এ free account তৈরি করুন এবং TURN Server → Credentials থেকে একটি credential তৈরি করুন।
2. Get credential → Show API Key থেকে TURN API key নিন; Dashboard-এর app domain-ও কপি করুন (যেমন `yourappname.metered.live`)।
3. Own Connect APK খুলে Settings → Call Connectivity-তে domain ও TURN API key বসিয়ে Save করুন।
4. পরের কল থেকে অ্যাপ Metered-এর ICE/TURN servers ব্যবহার করবে। TURN credentials না দিলে অ্যাপ Google STUN fallback ব্যবহার করবে; কিছু mobile network বা restrictive Wi-Fi-তে তখন কল নাও লাগতে পারে।

### Deploy
GitHub repository → Actions → Deploy Own Connect Call Push → Run workflow.

গুরুত্বপূর্ণ:
- Firebase service-account JSON বা Supabase access token কখনো repository-তে commit করবেন না।
- Android app-এর `google-services.json` client configuration; এটি service-account JSON নয়।
- Foreground call signaling Supabase-এ চলে; background push-এর জন্য এই Edge Function ও service account setup প্রয়োজন।
- TURN relay currently uses a public test relay. For production-grade reliability, configure a private TURN service and replace the test credentials in `OwnCallEngine.kt`.
