# Own Connect

A private, invitation-based Android messenger project.

## Current status
Native Android foundation using Kotlin and Jetpack Compose. The first milestone is a polished authentication interface and automated debug APK build.

**Important:** Authentication, messaging, media sharing, notifications, and calls are not connected yet. These will be implemented and tested in later milestones.

## Planned architecture
- Android: Kotlin + Jetpack Compose
- Authentication and data: Supabase Free tier with strict Row Level Security
- Push notifications: Firebase Cloud Messaging
- Voice/video: WebRTC peer-to-peer where possible

## Cost and privacy principles
- No paid services or billing will be enabled intentionally.
- Free-tier limits can change; the app must not silently switch to paid services.
- Never commit passwords, private keys, Supabase service-role keys, or Firebase service-account files.
- The planned member limit is admin-configurable (20, 50, 100, or unlimited) and must be enforced by the backend.

## Build
GitHub Actions builds a debug APK and uploads it as a workflow artifact.
