# Consumer ProGuard rules for the :core library.
#
# Analytics SDK (Sentry/PostHog) rules live in app/proguard-rules.pro because those SDKs
# are play-flavor only — keeping them out of :core keeps fdroid (F-Droid) builds clear of
# any analytics references.
