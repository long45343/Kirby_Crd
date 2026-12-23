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

#include <unistd.h>

#include <poll.h>
#include <sys/wait.h>

#include <atomic>
#include <chrono>
#include <cstdlib>
#include <string>

#include <gtest/gtest.h>

TEST(UpdaterOutputTest, FatalErrorsOverrideZeroExit) {
  EXPECT_TRUE(UpdaterOutputHasFatalError("ln: cannot create link: Permission denied\n"));
  EXPECT_TRUE(UpdaterOutputHasFatalError("cp: setxattr: Bad file descriptor\n"));
  EXPECT_TRUE(UpdaterOutputHasFatalError("write failed: No space left on device\n"));
  EXPECT_TRUE(UpdaterOutputHasFatalError("target is a Read-only file system\n"));
  EXPECT_TRUE(UpdaterOutputHasFatalError("mount: Operation not permitted\n"));
}

TEST(UpdaterOutputTest, KnownBenignOutputDoesNotFail) {
  EXPECT_FALSE(UpdaterOutputHasFatalError("cp: Too many symbolic links encountered\n"));
  EXPECT_FALSE(UpdaterOutputHasFatalError("Install completed successfully\n"));
}

TEST(UpdaterOutputTest, ReturnsAfterUpdaterExitWhenDescendantKeepsPipeOpen) {
  int output_pipe[2];
  ASSERT_EQ(0, pipe(output_pipe));
  static constexpr std::string_view kOutput = "Done!\n";
  ASSERT_EQ(static_cast<ssize_t>(kOutput.size()),
            write(output_pipe[1], kOutput.data(), kOutput.size()));

  std::atomic<bool> updater_finished(true);
  std::string captured;
  auto start = std::chrono::steady_clock::now();
  EXPECT_TRUE(ConsumeUpdaterOutput(output_pipe[0], updater_finished,
                                   [&](std::string_view output) { captured.append(output); }));
  auto elapsed = std::chrono::steady_clock::now() - start;

  EXPECT_EQ(kOutput, captured);
  EXPECT_LT(elapsed, std::chrono::seconds(2));
  close(output_pipe[0]);
  close(output_pipe[1]);
}

TEST(UpdaterOutputTest, GuardianDoesNotKeepUpdaterStatusPipeOpen) {
  int updater_pipe[2];
  int guardian_control_pipe[2];
  ASSERT_EQ(0, pipe(updater_pipe));
  ASSERT_EQ(0, pipe(guardian_control_pipe));

  pid_t guardian_pid = fork();
  ASSERT_NE(-1, guardian_pid);
  if (guardian_pid == 0) {
    close(guardian_control_pipe[1]);
    CloseInheritedUpdaterPipeFdsForGuardian(updater_pipe[0], updater_pipe[1]);
    char ignored;
    read(guardian_control_pipe[0], &ignored, sizeof(ignored));
    _exit(EXIT_SUCCESS);
  }

  close(guardian_control_pipe[0]);
  close(updater_pipe[1]);
  pollfd updater_poll = {
    .fd = updater_pipe[0],
    .events = POLLIN,
    .revents = 0,
  };
  EXPECT_EQ(1, poll(&updater_poll, 1, 1000));
  EXPECT_NE(0, updater_poll.revents & POLLHUP);

  close(updater_pipe[0]);
  close(guardian_control_pipe[1]);
  int guardian_status;
  ASSERT_EQ(guardian_pid, waitpid(guardian_pid, &guardian_status, 0));
  ASSERT_TRUE(WIFEXITED(guardian_status));
  EXPECT_EQ(EXIT_SUCCESS, WEXITSTATUS(guardian_status));
}
