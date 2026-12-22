package io.groo.damda.assistant.service;

import io.groo.damda.assistant.config.AssistantProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 동시에 열린 중계(묻기 + 흘려보내기)의 자리 — 사람당 · 전체(담다 챗봇 13-②, 알림 SSE 의 사람당 연결 상한 선례).
 *
 * <p>중계 하나는 요청 스레드 하나를 끝까지 쥔다(흘려보내기는 최대 {@code request-timeout} 90초). 자리를 못 잡으면 챗봇을
 * 부르지 않고 {@code ASSIST_011}. 숫자는 설정({@code max-relays-per-user} · {@code max-relays-total}).
 * 프로세스 안의 셈이다 — 인스턴스가 여럿이면 인스턴스마다 센다.
 *
 * <p><b>대화 자리</b>: 이어 묻는 요청은 대화 행마다 한 번에 하나만 중계한다(잡지 못하면 {@code conversation_busy}).
 * 다시 건네는 길은 챗봇에 {@code conversation} 없이 가서 챗봇의 같은 대화 겹침 막기가 걸리지 않는다 — 겹치면 챗봇 대화가
 * 둘 열리고 늦은 쪽 턴이 같은 턴 번호로 저장에 실패한다. 그래서 백엔드가 먼저 막는다. 새 대화에는 걸지 않는다.
 */
@Component
@RequiredArgsConstructor
public class RelaySlots {

    private final AssistantProperties properties;
    private final Map<Long, Integer> perUser = new HashMap<>();
    private final Set<Long> conversations = new HashSet<>();
    private int total;

    /** 자리를 잡으면 true. 잡았으면 반드시 {@link #release} 한다. */
    public synchronized boolean tryAcquire(Long userRowId) {
        int mine = perUser.getOrDefault(userRowId, 0);
        if (total >= properties.getMaxRelaysTotal() || mine >= properties.getMaxRelaysPerUser()) {
            return false;
        }
        perUser.put(userRowId, mine + 1);
        total++;
        return true;
    }

    public synchronized void release(Long userRowId) {
        Integer mine = perUser.get(userRowId);
        if (mine == null) {
            return;
        }
        if (mine <= 1) {
            perUser.remove(userRowId);
        } else {
            perUser.put(userRowId, mine - 1);
        }
        total--;
    }

    /** 대화 행 하나의 자리를 잡으면 true(이미 중계 중이면 false). 잡았으면 반드시 {@link #releaseConversation} 한다. */
    public synchronized boolean tryHoldConversation(Long conversationRowId) {
        return conversations.add(conversationRowId);
    }

    public synchronized void releaseConversation(Long conversationRowId) {
        conversations.remove(conversationRowId);
    }

    public synchronized int conversationsInUse() {
        return conversations.size();
    }

    public synchronized int inUse() {
        return total;
    }

    public synchronized int inUseBy(Long userRowId) {
        return perUser.getOrDefault(userRowId, 0);
    }
}
