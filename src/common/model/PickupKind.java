package common.model;

/** 바닥에 놓이는 일곱 종류. 수동 사용과 보유 슬롯은 기존 ItemType 네 종류만 사용한다. */
public sealed interface PickupKind permits ItemType, PickupKind.Upgrade {
    enum Upgrade implements PickupKind { CAPACITY, STREAM, SPEED }

    static PickupKind parse(String code) {
        return switch (code) {
            case "CAPACITY", "STREAM", "SPEED" -> Upgrade.valueOf(code);
            default -> ItemType.valueOf(code);
        };
    }
}
