plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}

// 建置輸出放到雲端硬碟之外，避免同步程式鎖檔（兩台電腦都有 D:\PCAssistantData）
val externalBuildRoot = file("D:/PCAssistantData/android-build/kenwood-tw")
if (file("D:/PCAssistantData").isDirectory) {
    allprojects {
        layout.buildDirectory.set(externalBuildRoot.resolve(if (path == ":") "root" else name))
    }
}
