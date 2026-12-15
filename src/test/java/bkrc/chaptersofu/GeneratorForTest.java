package bkrc.chaptersofu;

import bkrc.chaptersofu.*;

public class GeneratorForTest {
    public static String generateLoginId() {
        // 회원가입 loginId 규칙(영문·숫자·밑줄 4~20자)에 맞춰야 API 검증을 통과한다. UUID 의 하이픈을 빼고 앞 14자만 쓴다(총 20자).
        return "tester" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 14);
    }

    public static String generatePassword() {
        return "pass" + java.util.UUID.randomUUID().toString().substring(0, 8) + "!";
    }

    public static int generateItemId() {
        return (int) (Math.random() * 1000);
    }
}
