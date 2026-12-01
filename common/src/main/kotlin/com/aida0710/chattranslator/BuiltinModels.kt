package com.aida0710.chattranslator

/** プロンプトの形式と対応言語が同じモデルのまとまり */
enum class ModelFamily { TRANSLATE_GEMMA, PLAMO_TRANSLATE }

/**
 * モデルを動かす推論サーバー。
 * @param installBytes サーバー本体の大きさの目安。インストールの見積もりに足す (Vulkan 版の llama.cpp、実測した Python 環境)
 */
enum class InferenceServer(val displayName: String, val installBytes: Long) {
    LLAMA_CPP("llama.cpp", 30_000_000),
    MLX_LM("mlx-lm", 500_000_000),
    VLLM("vLLM", 9_500_000_000),
}

/** モデルの配布形式。形式を選ぶと推論サーバーも決まる */
enum class ModelFormat(val key: String, val server: InferenceServer) {
    GGUF("gguf", InferenceServer.LLAMA_CPP),
    MLX_4BIT("mlx_4bit", InferenceServer.MLX_LM),
    FP8("fp8", InferenceServer.VLLM),
    NVFP4("nvfp4", InferenceServer.VLLM),
    ;

    val label get() = T.tr("format.$key")

    /**
     * MLX は Apple silicon 専用。vLLM は x64 の NVIDIA GPU が前提で、macOS では動かない
     * (Windows では WSL2 の中で動かす。[WslCommandHost] を参照)
     */
    fun isAvailableOn(host: HostPlatform): Boolean = when (server) {
        InferenceServer.LLAMA_CPP -> true
        InferenceServer.MLX_LM -> host.os == HostPlatform.Os.MAC && host.arm && host.macOsMajorVersion >= MLX_MINIMUM_MACOS_MAJOR_VERSION
        InferenceServer.VLLM -> host.os != HostPlatform.Os.MAC && !host.arm
    }

    companion object {
        /** python/mlx-requirements.txt で固定した mlx の配布ファイルは macosx_14_0 以降しか無い */
        private const val MLX_MINIMUM_MACOS_MAJOR_VERSION = 14

        fun availableOn(host: HostPlatform): List<ModelFormat> = entries.filter { it.isAvailableOn(host) }
    }
}

/**
 * Hugging Face 上の配布物。[commit] で固定する:
 * MLX と PLaMo の vLLM 版はリポジトリ内の Python コードを実行するので、後から中身が変わったものを動かさないため。
 */
sealed interface ModelDistribution {
    val repository: String
    val commit: String
    val bytes: Long

    /** 翻訳キャッシュのキーに使う名前 */
    val cacheName: String
}

/** GGUF ファイル 1 つ */
data class SingleFileDistribution(
    override val repository: String,
    override val commit: String,
    val fileName: String,
    val sha256: String,
    override val bytes: Long,
) : ModelDistribution {
    override val cacheName get() = fileName
}

/** リポジトリ全体 (重み・トークナイザー・設定)。mlx-lm と vLLM はフォルダごと読む */
data class SnapshotDistribution(
    override val repository: String,
    override val commit: String,
    override val bytes: Long,
) : ModelDistribution {
    val directoryName get() = repository.substringAfterLast('/')
    override val cacheName get() = directoryName
}

/**
 * 内蔵 LLM で選べるモデル。値は Hugging Face の API (/api/models/<リポジトリ>/tree/<コミット>) から写したもの。
 * bytes は README や図を除いた、実際にダウンロードする量。
 * TranslateGemma は Google が GGUF・MLX・FP8・NVFP4 を配布していないので、コミュニティの変換版を使う。
 */
enum class BuiltinModel(val key: String, val family: ModelFamily, private val distributions: Map<ModelFormat, ModelDistribution>) {
    GEMMA_4B(
        "gemma_4b", ModelFamily.TRANSLATE_GEMMA,
        mapOf(
            ModelFormat.GGUF to SingleFileDistribution(
                "mradermacher/translategemma-4b-it-GGUF", "d37868f759d2f817a43d28dd80cf9f982ffa62fd",
                "translategemma-4b-it.Q4_K_M.gguf", "81200d03e843d2ec1ece6eeafe7d13cb6e5211e1fcd336ade55790b683a08330", 2_489_909_760,
            ),
            ModelFormat.MLX_4BIT to SnapshotDistribution("mlx-community/translategemma-4b-it-4bit", "5788ec08c047f3f2e17808101b8d9566ac930d58", 2_222_625_422),
            ModelFormat.FP8 to SnapshotDistribution("kaitchup/translategemma-4b-it-FP8-Dynamic", "5c971ddca4ea5f6456f175f26f4a2ab3f4084c86", 5_433_064_480),
            ModelFormat.NVFP4 to SnapshotDistribution("kaitchup/translategemma-4b-it-NVFP4", "46bb8fd760dcfcb9545bf119d1d43cb12341e2ef", 5_369_884_540),
        ),
    ),
    GEMMA_12B(
        "gemma_12b", ModelFamily.TRANSLATE_GEMMA,
        mapOf(
            ModelFormat.GGUF to SingleFileDistribution(
                "mradermacher/translategemma-12b-it-GGUF", "41d7c8aa650b26791225ad9d0597e674e680da96",
                "translategemma-12b-it.Q4_K_M.gguf", "b7aac4b4be7ab0c49b6556c29c4467e74313df7f1e95d9f9676bb2adf0afa528", 7_300_794_112,
            ),
            ModelFormat.MLX_4BIT to SnapshotDistribution("mlx-community/translategemma-12b-it-4bit", "f3dcfd54df14672fbcf0731086fb47a797a943ae", 6_659_045_311),
            ModelFormat.FP8 to SnapshotDistribution("kaitchup/translategemma-12b-it-FP8-Dynamic", "e1a94e8b45f834222ed6c3dce361458dc9b4e2d9", 13_660_324_912),
            ModelFormat.NVFP4 to SnapshotDistribution("kaitchup/translategemma-12b-it-NVFP4", "666b12f68a14fbea6af086dcea7615f7e81923cf", 10_962_977_562),
        ),
    ),
    PLAMO_0_8B(
        "plamo_0_8b", ModelFamily.PLAMO_TRANSLATE,
        mapOf(
            ModelFormat.GGUF to SingleFileDistribution(
                "pfnet/plamo-3-translate-0.8b-GGUF", "7de4409f84a9d70e3a5e87b81e84883d49f77b58",
                "plamo-3-translate-0.8b-Q4_K_M.gguf", "70891ec70dc7ab4205745a38307867c2881b99239f20327927633abfe4bc9ec6", 573_126_848,
            ),
            ModelFormat.MLX_4BIT to SnapshotDistribution("pfnet/plamo-3-translate-0.8b-MLX-4bit", "1e4243070fec9e40810240f894b60a86c792fc10", 979_436_370),
            ModelFormat.FP8 to SnapshotDistribution("pfnet/plamo-3-translate-0.8b-FP8", "1cef6f7199d636b56fbb5a2accfda33de6f90412", 1_224_480_401),
            ModelFormat.NVFP4 to SnapshotDistribution("pfnet/plamo-3-translate-0.8b-NVFP4", "132bdb079c05cd4aa1c18a48b053190f49af7cb6", 979_454_046),
        ),
    ),
    PLAMO_2B(
        "plamo_2b", ModelFamily.PLAMO_TRANSLATE,
        mapOf(
            ModelFormat.GGUF to SingleFileDistribution(
                "pfnet/plamo-3-translate-2b-GGUF", "caf0267797e8a4ae418e7d8c480746be2ea6040c",
                "plamo-3-translate-2b-Q4_K_M.gguf", "1ffd9073afcc70e35ccc942428aa2b73d7aa2b9ea779bf504b775369e0276c13", 1_807_203_040,
            ),
            ModelFormat.MLX_4BIT to SnapshotDistribution("pfnet/plamo-3-translate-2b-MLX-4bit", "b37bcfc26711a619f4e58abafc77262a8425483c", 2_414_643_740),
            ModelFormat.FP8 to SnapshotDistribution("pfnet/plamo-3-translate-2b-FP8", "30ccc331ff330ea8fcb8d08fe72d7b9d1cc73443", 3_433_312_522),
            ModelFormat.NVFP4 to SnapshotDistribution("pfnet/plamo-3-translate-2b-NVFP4", "5b1446b41017d928dc4aabe25d98a934440a77f5", 2_414_670_513),
        ),
    ),
    PLAMO_8B(
        "plamo_8b", ModelFamily.PLAMO_TRANSLATE,
        mapOf(
            ModelFormat.GGUF to SingleFileDistribution(
                "pfnet/plamo-3-translate-8b-GGUF", "724c63780fbdbd821c86d7b3378a630b10176246",
                "plamo-3-translate-8b-Q4_K_M.gguf", "94e5d3f91b421f7c8900ddaac27b11a19f7441426c954bbb25a2fd60a1640187", 5_280_445_728,
            ),
            ModelFormat.MLX_4BIT to SnapshotDistribution("pfnet/plamo-3-translate-8b-MLX-4bit", "79cbecfbceadb4b330b7e54a73f9a068cfa4e7ba", 6_069_793_053),
            ModelFormat.FP8 to SnapshotDistribution("pfnet/plamo-3-translate-8b-FP8", "a3dcdaccaa3a08a8a476abb19fe48dd4df992287", 9_417_754_921),
            ModelFormat.NVFP4 to SnapshotDistribution("pfnet/plamo-3-translate-8b-NVFP4", "ed1f11e7d18e99df250edf95efbb1b69a35fdec0", 6_069_821_289),
        ),
    ),
    ;

    val label get() = T.tr("model.$key")
    val shortLabel get() = T.tr("model.$key.short")

    fun distribution(format: ModelFormat): ModelDistribution = distributions.getValue(format)
}
