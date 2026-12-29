plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// main のコミット数を versionCode にする。push のたびに必ず上がるので、上書き更新が確実に「新しい版」になる。
// コミットしていない変更では上がらない。履歴を省いた clone(--depth)では小さくなるので使わない。
extra["gitVersionCode"] = providers.exec {
    commandLine("git", "rev-list", "--count", "HEAD")
    workingDir = rootDir
}.standardOutput.asText.get().trim().toInt()
