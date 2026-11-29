package kiwi.ashley.nicole.beatstudio.core.bundle

/**
 * Type trees of the Unity 2019.4 classes our bundles hold: AssetBundle, TextAsset, Sprite and Texture2D.
 *
 * They describe Unity's own field layout (the engine's schema, not game content), so the bundles
 * we write can be read by any Unity 2019.4 player and by tools such as AssetStudio.
 */
internal object TypeTrees {
    // Offsets into Unity's built-in common string table.
    private val ARRAY = TypeString.Common(49)
    private val BASE = TypeString.Common(55)
    private val BOOL = TypeString.Common(76)
    private val CHAR = TypeString.Common(81)
    private val DATA = TypeString.Common(106)
    private val FIRST = TypeString.Common(155)
    private val INT = TypeString.Common(222)
    private val MAP = TypeString.Common(241)
    private val M_NAME = TypeString.Common(427)
    private val M_SCRIPT = TypeString.Common(490)
    private val PAIR = TypeString.Common(543)
    private val PPTR_OBJECT = TypeString.Common(633)
    private val SECOND = TypeString.Common(778)
    private val SIZE = TypeString.Common(795)
    private val SINT64 = TypeString.Common(814)
    private val STRING = TypeString.Common(840)
    private val TEXT_ASSET = TypeString.Common(847)
    private val UNSIGNED_INT = TypeString.Common(934)
    private val VECTOR = TypeString.Common(981)

    private fun local(s: String) = TypeString.Local(s)

    // Meta flags used below.
    private const val ALIGN = 0x4000
    private const val ANY_CHILD_USES_ALIGN = 0x8000

    /** Nodes of a `string` field at [level]; [flags] are the string node's own flags, the rest follow Unity. */
    private fun string(level: Int, name: TypeString, flags: Int, arrayFlags: Int, elementFlags: Int) = listOf(
        TypeNode(level, STRING, name, -1, flags),
        TypeNode(level + 1, ARRAY, ARRAY, -1, arrayFlags, isArray = true),
        TypeNode(level + 2, INT, SIZE, 4, elementFlags),
        TypeNode(level + 2, CHAR, DATA, 1, elementFlags),
    )

    private fun plainString(level: Int, name: TypeString) = string(level, name, ANY_CHILD_USES_ALIGN, 0x4001, 0x1)

    private fun pptr(level: Int, name: TypeString) = listOf(
        TypeNode(level, PPTR_OBJECT, name, 12, 0),
        TypeNode(level + 1, INT, local("m_FileID"), 4, 0x800001),
        TypeNode(level + 1, SINT64, local("m_PathID"), 8, 0x800001),
    )

    private fun assetInfo(level: Int, name: TypeString) = listOf(
        TypeNode(level, local("AssetInfo"), name, 20, 0),
        TypeNode(level + 1, INT, local("preloadIndex"), 4, 0),
        TypeNode(level + 1, INT, local("preloadSize"), 4, 0),
    ) + pptr(level + 1, local("asset"))

    private val objectName = string(1, M_NAME, 0x88001, 0x84001, 0x80001)

    val textAsset = SerializedType(
        classId = SerializedFile.CLASS_TEXT_ASSET,
        typeHash = hex("486ba4e15dbd6aea8ac1a064305889c8"),
        nodes = listOf(TypeNode(0, TEXT_ASSET, BASE, -1, ANY_CHILD_USES_ALIGN)) +
            objectName +
            string(1, M_SCRIPT, 0x4008001, 0x4004001, 0x4000001),
    )

    val assetBundle = SerializedType(
        classId = SerializedFile.CLASS_ASSET_BUNDLE,
        typeHash = hex("97da5f4688e45a57c8b42d4f42497297"),
        nodes = buildList {
            add(TypeNode(0, local("AssetBundle"), BASE, -1, ANY_CHILD_USES_ALIGN, version = 3))
            addAll(objectName)
            add(TypeNode(1, VECTOR, local("m_PreloadTable"), -1, ANY_CHILD_USES_ALIGN))
            add(TypeNode(2, ARRAY, ARRAY, -1, ALIGN, isArray = true))
            add(TypeNode(3, INT, SIZE, 4, 0))
            addAll(pptr(3, DATA))
            add(TypeNode(1, MAP, local("m_Container"), -1, ANY_CHILD_USES_ALIGN))
            add(TypeNode(2, ARRAY, ARRAY, -1, ANY_CHILD_USES_ALIGN, isArray = true))
            add(TypeNode(3, INT, SIZE, 4, 0))
            add(TypeNode(3, PAIR, DATA, -1, ANY_CHILD_USES_ALIGN))
            addAll(plainString(4, FIRST))
            addAll(assetInfo(4, SECOND))
            addAll(assetInfo(1, local("m_MainAsset")))
            add(TypeNode(1, UNSIGNED_INT, local("m_RuntimeCompatibility"), 4, 0))
            addAll(plainString(1, local("m_AssetBundleName")))
            add(TypeNode(1, VECTOR, local("m_Dependencies"), -1, ANY_CHILD_USES_ALIGN))
            add(TypeNode(2, ARRAY, ARRAY, -1, ALIGN or ANY_CHILD_USES_ALIGN, isArray = true))
            add(TypeNode(3, INT, SIZE, 4, 0))
            addAll(plainString(3, DATA))
            add(TypeNode(1, BOOL, local("m_IsStreamedSceneAssetBundle"), 1, ALIGN))
            add(TypeNode(1, INT, local("m_ExplicitDataLayout"), 4, 0))
            add(TypeNode(1, INT, local("m_PathFlags"), 4, 0))
            add(TypeNode(1, MAP, local("m_SceneHashes"), -1, ANY_CHILD_USES_ALIGN))
            add(TypeNode(2, ARRAY, ARRAY, -1, ANY_CHILD_USES_ALIGN, isArray = true))
            add(TypeNode(3, INT, SIZE, 4, 0))
            add(TypeNode(3, PAIR, DATA, -1, ANY_CHILD_USES_ALIGN))
            addAll(plainString(4, FIRST))
            addAll(plainString(4, SECOND))
        },
    )

    /**
     * Parses a type tree written as text, one node per line: indentation (2 spaces per level), type,
     * name, byte size, meta flags in hex, then `[]` for array nodes and `vN` for node version N.
     * `@N` is Unity common string N; `~` stands for a space in a name.
     */
    private fun parse(classId: Int, typeHash: String, table: String): SerializedType {
        val nodes = table.lines().filter { it.isNotBlank() }.map { line ->
            val indent = line.length - line.trimStart().length
            val parts = line.trim().split(' ')
            fun str(s: String): TypeString =
                if (s.startsWith("@")) TypeString.Common(s.substring(1).toInt()) else TypeString.Local(s.replace('~', ' '))
            TypeNode(
                level = (indent - BASE_INDENT) / 2,
                type = str(parts[0]),
                name = str(parts[1]),
                byteSize = parts[2].toInt(),
                metaFlags = parts[3].toLong(16).toInt(),
                isArray = parts.drop(4).contains("[]"),
                version = parts.drop(4).firstOrNull { it.startsWith("v") }?.substring(1)?.toInt() ?: 1,
            )
        }
        return SerializedType(classId, hex(typeHash), nodes)
    }

    private const val BASE_INDENT = 8

    val sprite = parse(
        classId = 213,
        typeHash = "8c8aa545a03edeb9030f8f5042d06122",
        table = """
        Sprite @55 -1 8000
          @840 @427 -1 88001
            @49 @49 -1 84001 []
              @222 @795 4 80001
              @81 @106 1 80001
          @753 m_Rect 16 0 v2
            @161 x 4 0
            @161 y 4 0
            @161 width 4 0
            @161 height 4 0
          @988 m_Offset 8 200000
            @161 x 4 200000
            @161 y 4 200000
          @1006 m_Border 16 200000
            @161 x 4 200000
            @161 y 4 200000
            @161 z 4 200000
            @161 w 4 200000
          @161 m_PixelsToUnits 4 0
          @988 m_Pivot 8 200000
            @161 x 4 200000
            @161 y 4 200000
          @934 m_Extrude 4 0
          @76 m_IsPolygon 1 4000
          @543 m_RenderDataKey 24 0
            @208 @155 16 0
              @934 data[0] 4 0
              @934 data[1] 4 0
              @934 data[2] 4 0
              @934 data[3] 4 0
            @814 @778 8 0
          @981 m_AtlasTags -1 8000
            @49 @49 -1 c000 []
              @222 @795 4 0
              @840 @106 -1 8000
                @49 @49 -1 4001 []
                  @222 @795 4 1
                  @81 @106 1 1
          PPtr<SpriteAtlas> m_SpriteAtlas 12 4000
            @222 m_FileID 4 800001
            @814 m_PathID 8 800001
          SpriteRenderData m_RD -1 c000 v3
            @702 texture 12 0
              @222 m_FileID 4 800001
              @814 m_PathID 8 800001
            @702 alphaTexture 12 0
              @222 m_FileID 4 800001
              @814 m_PathID 8 800001
            @981 secondaryTextures -1 8000
              @49 @49 -1 c000 []
                @222 @795 4 0
                SecondarySpriteTexture @106 -1 8000
                  @702 texture 12 0
                    @222 m_FileID 4 800001
                    @814 m_PathID 8 800001
                  @840 name -1 c000
                    @49 @49 -1 4001 []
                      @222 @795 4 1
                      @81 @106 1 1
            @981 m_SubMeshes -1 8001
              @49 @49 -1 4001 []
                @222 @795 4 1
                SubMesh @106 48 1 v2
                  @934 firstByte 4 1
                  @934 indexCount 4 1
                  @222 topology 4 1
                  @934 baseVertex 4 1
                  @934 firstVertex 4 1
                  @934 vertexCount 4 1
                  @0 localAABB 24 1
                    @997 m_Center 12 200001
                      @161 x 4 200001
                      @161 y 4 200001
                      @161 z 4 200001
                    @997 m_Extent 12 200001
                      @161 x 4 200001
                      @161 y 4 200001
                      @161 z 4 200001
            @981 m_IndexBuffer -1 8001
              @49 @49 -1 4001 []
                @222 @795 4 1
                @928 @106 1 1
            VertexData m_VertexData -1 8001 v3
              @934 m_VertexCount 4 1
              @981 m_Channels -1 8001
                @49 @49 -1 4001 []
                  @222 @795 4 1
                  ChannelInfo @106 4 1
                    @928 stream 1 1
                    @928 offset 1 1
                    @928 format 1 1
                    @928 dimension 1 1
              @894 m_DataSize -1 4001 []
                @222 @795 4 1
                @928 @106 1 1
            @981 m_Bindpose -1 c001
              @49 @49 -1 4001 []
                @222 @795 4 1
                @245 @106 64 1
                  @161 e00 4 1
                  @161 e01 4 1
                  @161 e02 4 1
                  @161 e03 4 1
                  @161 e10 4 1
                  @161 e11 4 1
                  @161 e12 4 1
                  @161 e13 4 1
                  @161 e20 4 1
                  @161 e21 4 1
                  @161 e22 4 1
                  @161 e23 4 1
                  @161 e30 4 1
                  @161 e31 4 1
                  @161 e32 4 1
                  @161 e33 4 1
            @753 textureRect 16 0 v2
              @161 x 4 0
              @161 y 4 0
              @161 width 4 0
              @161 height 4 0
            @988 textureRectOffset 8 200000
              @161 x 4 200000
              @161 y 4 200000
            @988 atlasRectOffset 8 200000
              @161 x 4 200000
              @161 y 4 200000
            @934 settingsRaw 4 0
            @1006 uvTransform 16 200000
              @161 x 4 200000
              @161 y 4 200000
              @161 z 4 200000
              @161 w 4 200000
            @161 downscaleMultiplier 4 0
          @981 m_PhysicsShape -1 8000
            @49 @49 -1 c000 []
              @222 @795 4 0
              @981 @106 -1 8000
                @49 @49 -1 4000 []
                  @222 @795 4 0
                  @988 @106 8 200000
                    @161 x 4 200000
                    @161 y 4 200000
          @981 m_Bones -1 8000
            @49 @49 -1 c000 []
              @222 @795 4 0
              SpriteBone @106 -1 8000
                @840 name -1 c000
                  @49 @49 -1 4001 []
                    @222 @795 4 1
                    @81 @106 1 1
                @997 position 12 200000
                  @161 x 4 200000
                  @161 y 4 200000
                  @161 z 4 200000
                @741 rotation 16 200000
                  @161 x 4 200000
                  @161 y 4 200000
                  @161 z 4 200000
                  @161 w 4 200000
                @161 length 4 0
                @222 parentId 4 0
        """,
    )

    val texture2D = parse(
        classId = 28,
        typeHash = "512dc6156c2d621c9f03b4db6490f569",
        table = """
        @874 @55 -1 8000 v2
          @840 @427 -1 88001
            @49 @49 -1 84001 []
              @222 @795 4 80001
              @81 @106 1 80001
          @222 m_ForcedFallbackFormat 4 0
          @76 m_DownscaleFallback 1 4000
          @222 m_Width 4 10
          @222 m_Height 4 10
          @222 m_CompleteImageSize 4 10
          @222 m_TextureFormat 4 1
          @222 m_MipCount 4 10
          @76 m_IsReadable 1 0
          @76 m_IgnoreMasterTextureLimit 1 0
          @76 m_IsPreProcessed 1 1
          @76 m_StreamingMipmaps 1 4000
          @222 m_StreamingMipmapsPriority 4 4000
          @222 m_ImageCount 4 10
          @222 m_TextureDimension 4 1
          GLTextureSettings m_TextureSettings 24 0 v2
            @222 m_FilterMode 4 0
            @222 m_Aniso 4 0
            @161 m_MipBias 4 0
            @222 m_WrapU 4 0
            @222 m_WrapV 4 0
            @222 m_WrapW 4 0
          @222 m_LightmapFormat 4 0
          @222 m_ColorSpace 4 0
          @894 image~data -1 4001 []
            @222 @795 4 1
            @928 @106 1 1
          StreamingInfo m_StreamData -1 8000
            @934 offset 4 0
            @934 @795 4 0
            @840 path -1 8000
              @49 @49 -1 4001 []
                @222 @795 4 1
                @81 @106 1 1
        """,
    )

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
}
