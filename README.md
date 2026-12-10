# Own Connect

Private, invitation-only Android messenger project.

## Current project status (v1.8.0)

- v1.8.0: refreshed premium dark visual system, gradient surfaces, refined navigation, inbox/group/member cards, and chat bubbles.
- v1.8.0: added migration 015 to explicitly restore authenticated table privileges and RLS policies for pinned messages.

- Invitation-based email registration, email verification, login, password recovery, and encrypted local session storage.
- Member directory with search and editable personal display name and bio.
- One-to-one direct conversations and private group conversations.
- Group creation with optional existing members, owner role, and database-validated membership.
- Inbox previews, unread markers, read receipts for direct conversations, text messages, edit/delete, and reply-to-message.
- Messages and inbox use periodic refresh (not WebSocket push).
- Group management: add/remove members, promote/demote admins, transfer ownership, rename groups, leave groups, and owner-only group deletion.
- Group messages display the sender's profile name.
- Private image and file sharing (images, PDF, Office documents, ZIP; 15 MB maximum) using authenticated Supabase Storage and expiring signed links; images preview inside chat.
- Voice notes with waveform-style display, playback progress/seeking, 1x/1.5x/2x speed, explicit Send and Cancel controls during recording, and upload state.
- Refreshed dark premium UI across authentication, home navigation, inbox search, conversation headers, message bubbles and the responsive chat composer.
- v1.8.0: latest 200 messages are fetched first; chats auto-scroll to the newest message while preserving manual scroll-up reading, with a jump-to-latest indicator for incoming messages.
- v1.8.0: message reactions (👍 ❤️ 😂 😮 😢 🔥), pin/unpin, text-message forwarding, and direct-chat typing indicator.
- Private profile photo upload, avatar display, and last-seen/online status based on periodic presence updates.
- Android local notifications for incoming messages while the app process is running in the background; message polling continues while the app is active.
- True remote push notifications when the app is fully closed, voice/video calls, and end-to-end encryption are not enabled yet.

## Build APK

Open the **Actions** tab and download the `Own-Connect-debug` artifact from a successful **Android Debug APK** run. The artifact is a ZIP containing the debug APK.

## Supabase backend setup

1. Run migrations 001 through 007 in order if not already applied.
2. Run `supabase/migrations/008_v100_group_chat.sql` to enable secure group creation and membership RPCs.
3. Run `supabase/migrations/009_v110_group_management.sql` to enable group administration.
4. Run `supabase/migrations/010_v111_messages_table_permissions.sql` if you have not already applied it.
5. Run `supabase/migrations/011_v120_private_media_storage.sql` to enable private image/file sharing.
6. Run `supabase/migrations/012_v140_voice_message_storage.sql` to enable M4A voice messages if not already applied.
7. Run `supabase/migrations/013_v150_private_profile_avatars.sql` to enable private profile photos.
8. Run `supabase/migrations/014_v170_reactions_pins_typing.sql` to enable message reactions, pinned messages, and typing indicators.
9. Run `supabase/migrations/015_fix_pinned_messages_permissions.sql` to explicitly restore authenticated privileges and RLS policies for pinned messages if Pin returns HTTP 403.
10. Signup remains invitation-only. Never put a plain invitation code, service-role key, or other secret in this repository.
10. Keep the project URL and publishable/anon key in app configuration only. Never use the service-role key in the Android app or commit secrets.

## Security and cost notes

- Conversation media and profile photos are stored in separate private buckets. Conversation media is limited to 15 MB; profile photos are limited to 5 MB. Signed links expire after one hour.

- Row Level Security is enabled for profiles, conversations, memberships, and messages.
- Group creation, membership changes, role changes, ownership transfer, leaving, renaming, and deletion use security-definer RPCs with server-side authentication and role checks.
- Group creation accepts at most 100 invited members plus the owner; adding a member checks the same cap.
- Do not store highly sensitive data until end-to-end encryption and a security review are completed.

## Planned milestones

1. Configure Firebase Cloud Messaging and a trusted server-side sender for true push delivery (requires Firebase project configuration; no paid billing should be enabled without approval).
2. Supabase Realtime delivery and reconnect handling.
3. Voice/video calling (network traversal and relay costs need careful evaluation).
4. End-to-end encryption after protocol selection and independent security review.
