#!/bin/sh
# GitHub's Macs have Reduce Motion on. Ticker respects it, so the tests would never see a digit roll.
defaults write com.apple.universalaccess reduceMotion -bool false
defaults write com.apple.Accessibility ReduceMotionEnabled -bool false
killall cfprefsd
