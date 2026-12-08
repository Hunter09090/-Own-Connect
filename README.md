# Own Connect

Private, invitation-only Android messenger project.

## Current project status (v0.8.0)

- Invitation-based email registration, email verification, login, password recovery, and encrypted local session storage.
- Member directory, one-to-one conversations, inbox previews, unread markers, read receipts, text messages, edit/delete, and reply-to-message.
- Messages and inbox use periodic refresh (not WebSocket push).
- Member directory no longer queries the optional `profiles.last_seen_at` column.
- Group chat, media uploads, push notifications, voice/video calls, and end-to-end encryption are not implemented yet.

## Build APK

Open the **Actions** tab and download the `Own-Connect-debug` artifact from a successful **Android Debug APK** run. The artifact is a ZIP containing the debug APK.

## Supabase backend setup

1. Create a Supabase project on the free tier. Do not add a payment method or enable paid add-ons.
2. Open **SQL Editor** and run `supabase/migrations/001_initial_schema.sql`.
3. Generate a long random invitation code privately (do not put the plain code in this repository), then insert its SHA-256 hash:

   ```sql
   insert into public.invite_codes (code_hash, max_uses, expires_at)
   values (
     encode(extensions.digest('YOUR_LONG_RANDOM_INVITE_CODE', 'sha256'), 'hex'),
     1,
     now() + interval '30 days'
   );
   ```

4. Sign up the first account with the invitation code in Auth user metadata (`invite_code`). After signup, make that account an admin from SQL Editor:

   ```sql
   update public.profiles set is_admin = true where id = 'YOUR_AUTH_USER_UUID';
   ```

5. Change the member cap when needed:

   ```sql
   update public.app_settings set max_users = 50 where id = true;
   ```

6. Keep the project URL and publishable/anon key in app configuration only. Never use the service-role key in the Android app or commit secrets.

## Security and cost notes

- Signup is rejected unless a valid invitation is supplied; invitation use and member-cap checks happen in the database transaction.
- Row Level Security is enabled for profiles, conversations, memberships, and messages.
- The schema is a foundation. Before public release, add hardened group-member management, secure storage policies, rate limits, moderation/reporting, and security tests.
- Free-tier limits and provider policies can change. No promise of unlimited free storage, traffic, or TURN-relayed calls.
- Do not store highly sensitive data until end-to-end encryption and a security review are completed.

## Planned milestones

1. Group chat with secure member management
2. Photo, file, and voice-message uploads with Storage policies
3. Push notifications (requires Firebase project configuration)
4. WebSocket-based realtime messaging
5. Voice/video calling (network traversal and relay costs need careful evaluation)
6. End-to-end encryption after protocol selection and independent security review
