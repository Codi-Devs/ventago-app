#!/usr/bin/env ruby
# frozen_string_literal: true

require "fileutils"
require "open3"
require "tmpdir"

SCRIPT = File.expand_path("bump_version.rb", __dir__)
require File.expand_path("release_notes.rb", __dir__)

def write_fixture(root, version_name:, version_code:, marketing:, ios_build:)
  FileUtils.mkdir_p(File.join(root, "androidApp"))
  FileUtils.mkdir_p(File.join(root, "iosApp/Configuration"))
  File.write(
    File.join(root, "androidApp/build.gradle.kts"),
    <<~GRADLE
      android {
          defaultConfig {
              versionCode = #{version_code}
              versionName = "#{version_name}"
          }
          productFlavors {
              create("pos") {
                  versionNameSuffix = "-pos"
              }
          }
      }
    GRADLE
  )
  File.write(
    File.join(root, "iosApp/Configuration/Config.xcconfig"),
    <<~XCCONFIG
      CURRENT_PROJECT_VERSION=#{ios_build}
      MARKETING_VERSION=#{marketing}
    XCCONFIG
  )
end

def run_bump(root, *args)
  stdout, stderr, status = Open3.capture3("ruby", SCRIPT, "--root", root, *args)
  raise stderr unless status.success?

  stdout
end

Dir.mktmpdir("ventago-bump") do |root|
  write_fixture(root, version_name: "1.7.3", version_code: 67, marketing: "1.7.3", ios_build: 17)
  output = run_bump(root, "--bump", "patch")
  android = File.read(File.join(root, "androidApp/build.gradle.kts"))
  ios = File.read(File.join(root, "iosApp/Configuration/Config.xcconfig"))
  raise "patch bump failed:\n#{android}\n#{ios}\n#{output}" unless android.include?('versionName = "1.7.4"') &&
    android.include?("versionCode = 68") &&
    android.include?('versionNameSuffix = "-pos"') &&
    ios.include?("MARKETING_VERSION=1.7.4") &&
    ios.include?("CURRENT_PROJECT_VERSION=18")

  write_fixture(root, version_name: "1.7.3", version_code: 67, marketing: "1.7.3", ios_build: 17)
  run_bump(root, "--bump", "minor")
  android = File.read(File.join(root, "androidApp/build.gradle.kts"))
  ios = File.read(File.join(root, "iosApp/Configuration/Config.xcconfig"))
  raise "minor bump failed" unless android.include?('versionName = "1.8.0"') &&
    android.include?("versionCode = 68") &&
    ios.include?("MARKETING_VERSION=1.8.0") &&
    ios.include?("CURRENT_PROJECT_VERSION=18")

  write_fixture(root, version_name: "1.7.5", version_code: 69, marketing: "1.7.5", ios_build: 19)
  run_bump(root, "--version", "2.0.0")
  android = File.read(File.join(root, "androidApp/build.gradle.kts"))
  raise "explicit version failed" unless android.include?('versionName = "2.0.0"') &&
    android.include?("versionCode = 70")

  [
    [],
    ["--bump", "major"],
    ["--version", "2"],
    ["--bump", "patch", "--version", "1.8.0"]
  ].each do |args|
    _stdout, stderr, status = Open3.capture3("ruby", SCRIPT, "--root", root, *args)
    raise "expected failure for #{args.inspect}: #{stderr}" if status.success?
  end

  notes = File.join(root, "changelog.txt")
  File.write(notes, "# comentario\n\n")
  begin
    ReleaseNotes.read(notes)
    raise "empty changelog was accepted"
  rescue RuntimeError => error
    raise error.message unless error.message.include?("no notes")
  end

  File.write(notes, "Corrección del ticket.\n")
  text = ReleaseNotes.read(notes)
  raise "notes mismatch" unless text == "Corrección del ticket."
  ReleaseNotes.write_play(root, 68, text, "es-419")
  written = File.read(File.join(root, "fastlane/metadata/android/es-419/changelogs/68.txt"))
  raise "play changelog mismatch" unless written == text

  File.write(notes, "x" * 501)
  begin
    ReleaseNotes.read(notes)
    raise "long changelog was accepted"
  rescue RuntimeError => error
    raise error.message unless error.message.include?("500")
  end
end

puts "bump_version_test ok"
