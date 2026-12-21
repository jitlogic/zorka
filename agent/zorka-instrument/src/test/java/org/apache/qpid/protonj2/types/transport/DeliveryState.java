package org.apache.qpid.protonj2.types.transport;

/** Fake of the engine's {@code DeliveryState}: only its type, as {@code getType()} gives it. */
public interface DeliveryState {

    /** Fake of {@code DeliveryState.DeliveryStateType} (the real constants are capitalised like this). */
    enum DeliveryStateType {
        Accepted, Declared, Modified, Received, Rejected, Released, Transactional
    }

    DeliveryStateType getType();

    /** A state of the type (the real ones are {@code types.messaging.Accepted} and its siblings). */
    static DeliveryState of(DeliveryStateType type) {
        return new Fixed(type);
    }

    /** A state of one type. */
    final class Fixed implements DeliveryState {
        private final DeliveryStateType type;

        Fixed(DeliveryStateType type) {
            this.type = type;
        }

        @Override
        public DeliveryStateType getType() {
            return type;
        }
    }
}
