package kiwi.ashley.nicole.beatstudio.core.bundle

/**
 * Writes artwork bundles the way the mod loads them: it asks for
 * `Assets/Textures/AlbumArtwork/FooFighter_Everlong.png` in artwork.bundle (the name of the
 * template song the mod's custom songs are built on). The bundle holds a Sprite and a Texture2D
 * (512 x 512, ETC1, no mipmaps) whose pixels live in the bundle's `.resS` file.
 *
 * Names, path ids and sprite values are those of community-built artwork bundles.
 */
internal object ArtworkWriter {
    const val SIZE = 512
    private const val FORMAT_ETC_RGB4 = 34
    private const val ASSET_NAME = "FooFighter_Everlong"
    private const val CONTAINER_PATH = "assets/textures/albumartwork/foofighter_everlong.png"
    private const val BUNDLE_NAME = "77_artwork_foofighter_everlong"
    private const val SPRITE_PATH_ID = -5324002268519157343L
    private const val TEXTURE_PATH_ID = 6096213661473248544L
    private const val ASSET_BUNDLE_PATH_ID = 1L
    private const val PIXELS_PER_UNIT = 100f

    // Sprite render data key: a GUID and a local id, as Unity's sprite importer writes them.
    private val RENDER_DATA_GUID = longArrayOf(2191651474L, 1232634735L, 1927997327L, 2996181489L)
    private const val RENDER_DATA_LOCAL_ID = 21300000L

    fun write(etc1: ByteArray, cabName: String): ByteArray {
        val resName = "$cabName.resS"
        val file = SerializedFileWriter.write(
            unityVersion = UnityBundle.DEFAULT_REVISION,
            platform = TextAssetBundle.PLATFORM_ANDROID,
            types = listOf(TypeTrees.sprite, TypeTrees.assetBundle, TypeTrees.texture2D),
            // Unity orders objects by path id.
            objects = listOf(
                SerializedObjectData(SPRITE_PATH_ID, 0, sprite()),
                SerializedObjectData(ASSET_BUNDLE_PATH_ID, 1, assetBundle()),
                SerializedObjectData(TEXTURE_PATH_ID, 2, texture(etc1.size, "archive:/$cabName/$resName")),
            ),
        )
        return UnityBundle.write(
            listOf(
                BundleEntry(cabName, TextAssetBundle.FLAG_SERIALIZED_FILE, file),
                BundleEntry(resName, 0, etc1),
            ),
        )
    }

    private fun BinaryWriter.f32(v: Float) = i32(java.lang.Float.floatToRawIntBits(v))
    private fun BinaryWriter.pptr(pathId: Long) { i32(0); i64(pathId) }
    private fun BinaryWriter.rect() { f32(0f); f32(0f); f32(SIZE.toFloat()); f32(SIZE.toFloat()) }

    private fun sprite(): ByteArray = BinaryWriter(bigEndian = false).apply {
        alignedString(ASSET_NAME)
        rect() // m_Rect
        f32(0f); f32(0f) // m_Offset
        repeat(4) { f32(0f) } // m_Border
        f32(PIXELS_PER_UNIT)
        f32(0.5f); f32(0.5f) // m_Pivot
        u32(1) // m_Extrude
        u8(0); align(4) // m_IsPolygon
        RENDER_DATA_GUID.forEach { u32(it) }
        i64(RENDER_DATA_LOCAL_ID)
        i32(0) // m_AtlasTags
        pptr(0) // m_SpriteAtlas

        // m_RD
        pptr(TEXTURE_PATH_ID) // texture
        pptr(0) // alphaTexture
        i32(0) // secondaryTextures
        i32(1) // m_SubMeshes: one quad
        u32(0); u32(6); i32(0); u32(0); u32(0); u32(4)
        repeat(6) { f32(0f) } // localAABB
        // m_IndexBuffer: two triangles, 16-bit indices
        val indices = intArrayOf(3, 0, 1, 2, 1, 0)
        i32(indices.size * 2)
        indices.forEach { u16(it) }
        align(4)
        // m_VertexData: 4 vertices, positions in stream 0, texture coordinates (left at 0) in stream 1
        u32(4)
        i32(14)
        for (channel in 0 until 14) {
            when (channel) {
                0 -> bytes(byteArrayOf(0, 0, 0, 3)) // position: float x3
                4 -> bytes(byteArrayOf(1, 0, 0, 2)) // uv0: float x2
                else -> bytes(ByteArray(4))
            }
        }
        val half = SIZE / PIXELS_PER_UNIT / 2
        val positions = floatArrayOf(-half, half, 0f, half, -half, 0f, half, half, 0f, -half, -half, 0f)
        i32(positions.size * 4 + 4 * 8)
        positions.forEach { f32(it) }
        bytes(ByteArray(4 * 8))
        align(4)
        i32(0) // m_Bindpose
        rect() // textureRect
        f32(0f); f32(0f) // textureRectOffset
        f32(-1f); f32(-1f) // atlasRectOffset
        u32(64) // settingsRaw: full rect, no packing
        f32(PIXELS_PER_UNIT); f32(SIZE / 2f); f32(PIXELS_PER_UNIT); f32(SIZE / 2f) // uvTransform
        f32(1f) // downscaleMultiplier

        i32(0) // m_PhysicsShape
        i32(0) // m_Bones
    }.toByteArray()

    private fun assetBundle(): ByteArray = BinaryWriter(bigEndian = false).apply {
        alignedString(BUNDLE_NAME)
        i32(2) // m_PreloadTable
        pptr(SPRITE_PATH_ID)
        pptr(TEXTURE_PATH_ID)
        i32(2) // m_Container: the texture and the sprite under the same path
        for (asset in longArrayOf(TEXTURE_PATH_ID, SPRITE_PATH_ID)) {
            alignedString(CONTAINER_PATH)
            i32(0); i32(2); pptr(asset)
        }
        i32(0); i32(0); pptr(0) // m_MainAsset
        u32(1) // m_RuntimeCompatibility
        alignedString(BUNDLE_NAME)
        i32(0) // m_Dependencies
        u8(0); align(4) // m_IsStreamedSceneAssetBundle
        i32(0) // m_ExplicitDataLayout
        i32(7) // m_PathFlags
        i32(0) // m_SceneHashes
    }.toByteArray()

    private fun texture(imageSize: Int, resPath: String): ByteArray = BinaryWriter(bigEndian = false).apply {
        alignedString(ASSET_NAME)
        i32(7) // m_ForcedFallbackFormat
        u8(0); align(4) // m_DownscaleFallback
        i32(SIZE); i32(SIZE)
        i32(imageSize)
        i32(FORMAT_ETC_RGB4)
        i32(1) // m_MipCount
        u8(0); u8(0); u8(0); u8(0) // readable, ignore master limit, preprocessed, streaming mipmaps
        i32(0) // m_StreamingMipmapsPriority
        i32(1) // m_ImageCount
        i32(2) // m_TextureDimension: 2D
        // m_TextureSettings: bilinear, aniso 1, no mip bias, clamp U and V
        i32(1); i32(1); f32(0f); i32(1); i32(1); i32(0)
        i32(6) // m_LightmapFormat
        i32(1) // m_ColorSpace: sRGB
        i32(0) // image data: none inline, it is in the .resS file
        u32(0) // m_StreamData offset
        u32(imageSize.toLong())
        alignedString(resPath)
    }.toByteArray()
}
