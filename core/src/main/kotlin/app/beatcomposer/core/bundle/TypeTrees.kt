package app.beatcomposer.core.bundle

/**
 * Type trees of the Unity 2019.4 classes our bundles hold: AssetBundle and TextAsset.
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

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
}
