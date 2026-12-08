# Own Connect

Private, invitation-only Android messenger project.

## Current project status (v1.2.0)

- Invitation-based email registration, email verification, login, password recovery, and encrypted local session storage.
- Member directory with search and editable personal display name and bio.
- One-to-one direct conversations and private group conversations.
- Group creation with optional existing members, owner role, and database-validated membership.
- Inbox previews, unread markers, read receipts for direct conversations, text messages, edit/delete, and reply-to-message.
- Messages and inbox use periodic refresh (not WebSocket push).
- Group management: add/remove members, promote/demote admins, transfer ownership, rename groups, leave groups, and owner-only group deletion.
- Group messages display the sender's profile name.
- Private image and file sharing (images, PDF, Office documents, ZIP; 15 MB maximum) using authenticated Supabase Storage and expiring signed links.
- Voice notes, push notifications, avatars, voice/video calls, and end-to-end encryption are not implemented yet.

## Build APK

Open the **Actions** tab and download the `Own-Connect-debug` artifact from a successful **Android Debug APK** run. The artifact is a ZIP containing the debug APK.

## Supabase backend setup

1. Run migrations 001 through 007 in order if not already applied.
2. Run `supabase/migrations/008_v100_group_chat.sql` to enable secure group creation and membership RPCs.
3. Run `supabase/migrations/009_v110_group_management.sql` to enable group administration.
4. Run `supabase/migrations/010_v111_messages_table_permissions.sql` if you have not already applied it.
5. Run `supabase/migrations/011_v120_private_media_storage.sql` to enable private image/file sharing.
4. Signup remains invitation-only. Never put a plain invitation code, service-role key, or other secret in this repository.
6. Keep the project URL and publishable/anon key in app configuration only. Never use the service-role key in the Android app or commit secrets.

## Security and cost notes

- Media is stored in a private bucket; only authenticated members of the relevant conversation can read objects. Signed download links expire after one hour. Uploads are limited to 15 MB.

- Row Level Security is enabled for profiles, conversations, memberships, and messages.
- Group creation, membership changes, role changes, ownership transfer, leaving, renaming, and deletion use security-definer RPCs with server-side authentication and role checks.
- Group creation accepts at most 100 invited members plus the owner; adding a member checks the same cap.
- Do not store highly sensitive data until end-to-end encryption and a security review are completed.

## Planned milestones

1. Voice-message uploads and playback.
2. Push notifications (requires Firebase project configuration and a trusted server-side sender).
3. Supabase Realtime delivery and reconnect handling.
4. Voice/video calling (network traversal and relay costs need careful evaluation).
5. End-to-end encryption after protocol selection and independent security review.
