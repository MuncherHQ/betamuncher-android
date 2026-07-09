# Consumer ProGuard rules for the :core library.
#
# Analytics SDK (Sentry/PostHog) keep rules live in app/proguard-rules.pro because those
# SDKs are pro-flavor only — keeping them out of the open :core module keeps free/F-Droid
# builds free of any analytics references.
