package example.contentpack.gunsmith;

/** 打开界面时的两种模式：改装（主手有枪）与组装（主手无枪）。 */
public enum GunsmithMode {
    MODIFY,
    ASSEMBLE;

    public static GunsmithMode byId(int id) {
        return id == ASSEMBLE.ordinal() ? ASSEMBLE : MODIFY;
    }
}
