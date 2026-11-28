# PocketLauncher R8 rules: none are needed (checked for 1.0.0).
#
# - Every library ships its own consumer rules: kotlinx.serialization (the generated serializers of the snapshot rows
#   and the settings' navigation routes), Room, DataStore and its Protocol Buffers runtime, Navigation, Compose.
# - The app's own reflection reaches framework classes only (android.app.StatusBarManager), which R8 never renames.
# - Settings and the layout are stored by enum names and serial names, which R8 keeps as string constants.
# - Activities, services and receivers are kept through the manifest.
#
# R8 reported no missing classes for the release or preview build. Add a rule here only with the reason beside it.
