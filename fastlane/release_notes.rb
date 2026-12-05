#!/usr/bin/env ruby
# frozen_string_literal: true

require "fileutils"

module ReleaseNotes
  PLAY_LIMIT = 500

  module_function

  def read(path)
    raise "changelog was not found at #{path}" unless File.file?(path)

    text = File.read(path, encoding: "UTF-8").lines.reject { |line| line.strip.empty? || line.strip.start_with?("#") }.join.strip
    raise "changelog has no notes. Write them in #{path}" if text.empty?
    if text.length > PLAY_LIMIT
      raise "changelog has #{text.length} characters. Play allows #{PLAY_LIMIT}"
    end

    text
  end

  def write_play(root, version_code, text, locale)
    directory = File.join(root, "fastlane/metadata/android", locale, "changelogs")
    FileUtils.mkdir_p(directory)
    File.write(File.join(directory, "#{version_code}.txt"), text, encoding: "UTF-8")
  end
end
