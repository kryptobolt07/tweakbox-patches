extension {
    name = "extensions/reddit.mpe"
}

android {
    namespace = "app.tweakbox.extension.reddit"
    defaultConfig {
        minSdk = 26
    }
}

// Compile against the stable API. Reddit supplies OkHttp at runtime.
dependencies {
    compileOnly("com.squareup.okhttp3:okhttp:4.12.0")
}
