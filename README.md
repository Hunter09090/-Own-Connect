# Own Connect

Private, invitation-only Android messenger project.

## Current project status (v0.9.0)

- Invitation-based email registration, email verification, login, password recovery, and encrypted local session storage.
- Member directory with search and editable personal display name and bio.
- One-to-one conversations, inbox previews, unread markers, read receipts, text messages, edit/delete, and reply-to-message.
- Messages and inbox use periodic refresh (not WebSocket push).
- Group chat, photo/file/voice uploads, push notifications, voice/video calls, avatars, and end-to-end encryption are not implemented yet.

## Build APK

Open the **Actions** tab and download the `Own-Connect-debug` artifact from a successful **Android Debug APK** run. The artifact is a ZIP containing the debug APK.

## Supabase backend setup

1. Run migrations 001 through 006 in order if not already applied.
2. Run `supabase/migrations/007_v090_profile_editing.sql` to allow users to update only their own display name and bio.
3. Signup remains invitation-only. Never put a plain invitation code, service-role key, or other secret in this repository.
4. Keep the project URL and publishable/anon key in app configuration only. Never use the service-role key in the Android app or commit secrets.

## Security and cost notes

- Row Level Security is enabled for profiles, conversations, memberships, and messages.
- Profile edits are limited by the database policy to the signed-in user's own profile. The database trigger preserves the admin flag.
- Free-tier limits and provider policies can change. No promise of unlimited free storage, traffic, or TURN-relayed calls.
- Do not store highly sensitive data until end-to-end encryption and a security review are completed.

## Planned milestones

1. Group chat with hardened member-management RPCs and RLS.
2. Photo, file, and voice-message uploads with private Storage policies.
3. Push notifications (requires Firebase project configuration and a trusted server-side sender).
4. Supabase Realtime delivery and reconnect handling.
5. Voice/video calling (network traversal and relay costs need careful evaluation).
6. End-to-end encryption after protocol selection and independent security review.
