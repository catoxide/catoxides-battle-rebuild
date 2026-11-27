package example.contentpack.gunsmith;

/** 界面入口来源；TABLE 预留给后续枪台，当前只接受 KEY。 */
public enum GunsmithSource {
    KEY,
    TABLE;

    public static GunsmithSource byId(int id) {
        return id == TABLE.ordinal() ? TABLE : KEY;
    }
}
