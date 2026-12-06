# Android emulator + x86_64 system image, for previewing the app on a Linux laptop.
# Build: nix-build dev/emulator.nix -o .emulator-sdk
{ pkgs ? import <nixpkgs> {
    config = { android_sdk.accept_license = true; allowUnfree = true; };
  } }:
(pkgs.androidenv.composeAndroidPackages {
  platformVersions = [ "35" ];
  includeEmulator = true;
  includeSystemImages = true;
  systemImageTypes = [ "google_apis" ];
  abiVersions = [ "x86_64" ];
  includeNDK = false;
}).androidsdk
