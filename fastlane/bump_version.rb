#!/usr/bin/env ruby
# frozen_string_literal: true

require "optparse"

ANDROID_GRADLE = "androidApp/build.gradle.kts"
IOS_CONFIG = "iosApp/Configuration/Config.xcconfig"

def replace_once!(text, regex, replacement, label)
  count = 0
  updated = text.gsub(regex) do
    count += 1
    replacement
  end
  raise "#{label} matched #{count} times; expected 1" unless count == 1

  updated
end

def marketing_parts(version)
  parts = version.split(".")
  unless parts.length == 3 && parts.all? { |part| part.match?(/\A\d+\z/) }
    raise "version must be major.minor.patch, got #{version.inspect}"
  end

  parts.map(&:to_i)
end

def next_marketing(current, bump)
  major, minor, patch = marketing_parts(current)
  case bump
  when "patch"
    "#{major}.#{minor}.#{patch + 1}"
  when "minor"
    "#{major}.#{minor + 1}.0"
  else
    raise "bump must be patch or minor, got #{bump.inspect}"
  end
end

options = { root: Dir.pwd, version: nil, bump: nil }
OptionParser.new do |opts|
  opts.on("--root PATH") { |value| options[:root] = value }
  opts.on("--version VERSION") { |value| options[:version] = value }
  opts.on("--bump KIND") { |value| options[:bump] = value }
end.parse!

if options[:bump] && options[:version]
  raise "use either --bump or --version"
end
if options[:bump].nil? && options[:version].nil?
  raise "pass --bump patch (1.7.3 -> 1.7.4) or --bump minor (1.7.3 -> 1.8.0)"
end
unless options[:bump].nil? || %w[patch minor].include?(options[:bump])
  raise "bump must be patch or minor, got #{options[:bump].inspect}"
end

root = File.expand_path(options[:root])
android_path = File.join(root, ANDROID_GRADLE)
ios_path = File.join(root, IOS_CONFIG)
android = File.read(android_path)
ios = File.read(ios_path)

current_name = android[/versionName = "([^"]+)"/, 1] or raise "versionName was not found"
current_code = android[/versionCode = (\d+)/, 1] or raise "versionCode was not found"
current_ios_build = ios[/CURRENT_PROJECT_VERSION=(\d+)/, 1] or raise "CURRENT_PROJECT_VERSION was not found"

marketing = options[:version] || next_marketing(current_name, options[:bump])
marketing_parts(marketing)

new_code = current_code.to_i + 1
new_ios_build = current_ios_build.to_i + 1

android = replace_once!(android, /versionCode = \d+/, "versionCode = #{new_code}", "versionCode")
android = replace_once!(android, /versionName = "[^"]+"/, "versionName = \"#{marketing}\"", "versionName")
ios = replace_once!(ios, /CURRENT_PROJECT_VERSION=\d+/, "CURRENT_PROJECT_VERSION=#{new_ios_build}", "CURRENT_PROJECT_VERSION")
ios = replace_once!(ios, /MARKETING_VERSION=\S+/, "MARKETING_VERSION=#{marketing}", "MARKETING_VERSION")

File.write(android_path, android)
File.write(ios_path, ios)

puts "ANDROID_VERSION=#{marketing}"
puts "ANDROID_VERSION_CODE=#{new_code}"
puts "IOS_VERSION=#{marketing}"
puts "IOS_BUILD=#{new_ios_build}"
