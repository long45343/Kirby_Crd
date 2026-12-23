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

#include "private/updater_output.h"

#include <errno.h>
#include <poll.h>
#include <unistd.h>

#include <algorithm>
#include <array>
#include <chrono>
#include <optional>

bool UpdaterOutputHasFatalError(std::string_view output) {
  static constexpr std::array<std::string_view, 5> kFatalErrors = {
    "Permission denied",     "Bad file descriptor",     "No space left on device",
    "Read-only file system", "Operation not permitted",
  };

  return std::any_of(kFatalErrors.begin(), kFatalErrors.end(), [output](std::string_view error) {
    return output.find(error) != output.npos;
  });
}

bool ConsumeUpdaterOutput(int fd, const std::atomic<bool>& updater_finished,
                          const std::function<void(std::string_view)>& consumer) {
  using std::chrono::steady_clock;
  static constexpr int kPollIntervalMillis = 100;
  static constexpr auto kPostExitDrain = std::chrono::milliseconds(500);

  std::array<char, 4096> buffer;
  std::optional<steady_clock::time_point> updater_exit_seen;
  while (true) {
    if (updater_finished.load()) {
      if (!updater_exit_seen.has_value()) {
        updater_exit_seen = steady_clock::now();
      } else if (steady_clock::now() - *updater_exit_seen >= kPostExitDrain) {
        return true;
      }
    }

    pollfd output_poll = {
      .fd = fd,
      .events = POLLIN,
      .revents = 0,
    };
    int poll_result;
    do {
      poll_result = poll(&output_poll, 1, kPollIntervalMillis);
    } while (poll_result == -1 && errno == EINTR);
    if (poll_result == -1) {
      return false;
    }
    if (poll_result == 0) {
      continue;
    }

    if ((output_poll.revents & POLLIN) != 0) {
      ssize_t bytes_read;
      do {
        bytes_read = read(fd, buffer.data(), buffer.size());
      } while (bytes_read == -1 && errno == EINTR);
      if (bytes_read > 0) {
        consumer(std::string_view(buffer.data(), bytes_read));
        continue;
      }
      if (bytes_read == 0) {
        return true;
      }
      return false;
    }
    if ((output_poll.revents & POLLHUP) != 0) {
      return true;
    }
    if ((output_poll.revents & (POLLERR | POLLNVAL)) != 0) {
      return false;
    }
  }
}

void CloseInheritedUpdaterPipeFdsForGuardian(int read_fd, int write_fd) {
  if (read_fd >= 0) {
    close(read_fd);
  }
  if (write_fd >= 0 && write_fd != read_fd) {
    close(write_fd);
  }
}
