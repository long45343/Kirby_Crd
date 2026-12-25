/*
 * Copyright (C) 2026 crDroid Android Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <stdint.h>

#include <string>

enum class RecoveryLang {
  EN = 0,
  ZH = 1,
  RU = 2,
};

void RecoveryI18nSetLocale(const std::string& locale);
RecoveryLang RecoveryI18nGetLang();
uint32_t RecoveryI18nGeneration();
const char* RecoveryI18nTr(const char* en);
