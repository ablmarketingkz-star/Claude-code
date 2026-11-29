package kz.tvpult;

/** Ошибка с понятным пользователю текстом. */
final class TvException extends Exception {
    TvException(String message) {
        super(message);
    }
}
