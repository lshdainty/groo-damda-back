package io.groo.damda.stock.exception;

/**
 * 고정 레코드 마스터파일의 크기가 레코드 크기로 나눠떨어지지 않는다 — 파일 구조가 바뀐 신호다.
 *
 * <p>밀린 채로 자르면 그럴듯한 쓰레기가 나오므로 파서는 한 건도 만들지 않고 이 예외를 던진다. 동기화는 그 파일을
 * 실패로 두고 기존 원천을 그대로 쓰며, 회차 기록은 이 타입으로 {@code LAYOUT_CHANGED} 를 가른다(메시지를 보지 않는다).
 */
public class MasterFileLayoutChangedException extends KisMasterFileException {

    public MasterFileLayoutChangedException(String message) {
        super(message);
    }
}
