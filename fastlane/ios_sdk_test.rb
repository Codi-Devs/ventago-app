# frozen_string_literal: true

# bundle exec ruby fastlane/ios_sdk_test.rb
require "tmpdir"
require "fastlane_core/ipa_file_analyser"

# Exercise the actual lanes without loading credentials or contacting stores.
class ReleaseTest
  class Rejected < StandardError; end

  module UI
    def self.message(*) = nil
    def self.important(*) = nil
    def self.user_error!(message) = raise(Rejected, message)
  end

  def self.opt_out_usage = nil
  def self.desc(*) = nil
  def self.lane(name, &block) = define_method(name, &block)

  class_eval(File.read(File.join(__dir__, "Fastfile")), "Fastfile")

  attr_accessor :repo_root, :export
  def ios_env! = nil
  def release_notes! = "test"
  def read_marketing_version = "1.7.8"
  def read_ios_build = "22"
  def archive_ios = export
  def upload_testflight(_, ipa) = ipa
end

def expect_rejection(pattern)
  yield
  raise "Expected rejection"
rescue ReleaseTest::Rejected => error
  raise unless pattern.match?(error.message)
end

def write_ipa(path, **overrides)
  plist = CFPropertyList::List.new
  plist.value = CFPropertyList.guess({
    "CFBundleIdentifier" => "com.tecodigi.ventago.app",
    "CFBundleShortVersionString" => "1.7.8",
    "CFBundleVersion" => "22",
    "DTSDKName" => "iphoneos27.0",
    "DTXcode" => "2700"
  }.merge(overrides))
  Zip::OutputStream.open(path) do |zip|
    zip.put_next_entry("Payload/VentaGo.app/Info.plist")
    zip.write(plist.to_str(CFPropertyList::List::FORMAT_BINARY))
  end
end

Dir.mktmpdir do |dir|
  lanes = ReleaseTest.new
  lanes.repo_root = dir
  cached = File.join(dir, "VentaGo.ipa")
  lanes.export = File.join(dir, "export.ipa")
  ENV["PATH"] = dir
  { "xcodebuild" => "Xcode $XCODE", "xcrun" => "$SDK" }.each do |tool, output|
    path = File.join(dir, tool)
    File.write(path, "#!/bin/sh\necho \"#{output}\"\n")
    File.chmod(0o700, path)
  end

  [["26.3", "26.2"], ["27.0", "26.2"], ["26.3", "27.0"], ["27", ""]].each do |xcode, sdk|
    ENV["XCODE"], ENV["SDK"] = xcode, sdk
    expect_rejection(/ITMS-90725/) { lanes.release(bump: "patch") }
  end

  write_ipa(cached, "DTSDKName" => "iphoneos26.2", "DTXcode" => "2630")
  expect_rejection(/ITMS-90725/) { lanes.ios_testflight }
  ENV["XCODE"], ENV["SDK"] = "27.1", "27.1"
  write_ipa(lanes.export)
  raise "Old IPA reused" unless lanes.ios_testflight == lanes.export

  [{"DTSDKName" => "iphoneos26.2"}, {"DTSDKName" => "iphonesimulator27.0"},
   {"DTSDKName" => ""}, {"DTXcode" => "2630"}, {"CFBundleVersion" => "21"},
   {"CFBundleShortVersionString" => "1.7.7"}, {"CFBundleIdentifier" => "other"}].each do |fields|
    write_ipa(lanes.export, **fields)
    expect_rejection(/IPA inválido/) { lanes.ios_testflight }
  end

  write_ipa(cached, "DTSDKName" => "iphoneos28.1", "DTXcode" => "2810")
  raise "Valid IPA ignored" unless lanes.ios_testflight == cached
end
puts "ios_sdk_test ok"
