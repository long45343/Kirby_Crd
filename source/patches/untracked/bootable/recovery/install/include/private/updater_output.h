/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#pragma once

#include <atomic>
#include <functional>
#include <string_view>

// Returns true when updater stdout/stderr contains an error that must override a zero child exit
// status.
bool UpdaterOutputHasFatalError(std::string_view output);

// Copies updater output to |consumer| until EOF. After the updater itself exits, drain for a
// short bounded interval and return even if a descendant still holds the inherited output fd.
// Returns false on a poll or read failure.
bool ConsumeUpdaterOutput(int fd, const std::atomic<bool>& updater_finished,
                          const std::function<void(std::string_view)>& consumer);

// The SELinux guardian is forked after the updater status pipe is created. Close the guardian's
// inherited copies so it cannot keep the status pipe alive after the updater exits.
void CloseInheritedUpdaterPipeFdsForGuardian(int read_fd, int write_fd);
