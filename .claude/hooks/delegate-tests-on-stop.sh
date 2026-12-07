#!/bin/bash
# Stop 훅: Claude가 응답을 마칠 때, 이번 작업에서 새로 생긴 src/main/java 클래스 중 테스트가 없는 것을 모아
# test-writer 서브에이전트에게 테스트 작성을 맡기라고 한 번 지시한다.
#
# 설계 이유
# - 기존 PostToolUse(Write) 훅은 파일마다 발동해 미완성 클래스에 테스트를 요구하고, 클래스가 여러 개면 지시도 여러 번 나갔다.
#   Stop 시점에 모으면 구현이 끝난 뒤 한 번만 지시할 수 있다.
# - 훅은 서브에이전트를 직접 실행할 수 없다. decision=block 의 reason 으로 Claude에게 위임을 지시할 뿐이다.
# - "새 클래스"는 git 기준(추적되지 않은 파일 + 새로 add 된 파일)으로 찾는다. 그래서 IDE에서 만든 파일도 잡힌다.
#
# 주의할 점
# - stop_hook_active=true 이면 이미 이 훅 때문에 이어서 작업한 뒤 다시 멈추는 중이므로 바로 통과시켜 무한 반복을 막는다.
# - 사용자가 테스트를 건너뛰기로 한 클래스를 매 응답마다 다시 요구하지 않도록, 이미 알린 파일은 세션별 상태 파일에 기록해 재알림하지 않는다.
# - 서브에이전트가 멈출 때는 Stop 이 아니라 SubagentStop 이벤트가 발생하므로 이 훅이 서브에이전트 안에서 다시 돌지 않는다.

input=$(cat)

[ "$(printf '%s' "$input" | jq -r '.stop_hook_active // false')" = "true" ] && exit 0

project_root="${CLAUDE_PROJECT_DIR:-$(printf '%s' "$input" | jq -r '.cwd // empty')}"
[ -n "$project_root" ] || exit 0
cd "$project_root" || exit 0
git rev-parse --is-inside-work-tree >/dev/null 2>&1 || exit 0

session_id=$(printf '%s' "$input" | jq -r '.session_id // "unknown"')
state_file="${TMPDIR:-/tmp}/claude-test-delegate-${session_id}.txt"
touch "$state_file"

# 추적되지 않은 파일(??)과 새로 스테이징된 파일(A)만 "새 클래스"로 본다. 수정(M)된 기존 클래스는 대상이 아니다.
# --untracked-files=all 이 없으면 새 디렉터리 안의 파일이 디렉터리 하나로 뭉쳐 보여 누락된다.
new_files=$(git status --porcelain --untracked-files=all -- 'src/main/java' \
  | awk '$1=="??" || $1=="A" || $1=="AM" {print $2}' \
  | grep '\.java$')

targets=()
while IFS= read -r rel; do
  [ -n "$rel" ] || continue
  file="$project_root/$rel"
  [ -f "$file" ] || continue
  name=$(basename "$rel" .java)

  # 로직이 없어 단위 테스트 가치가 낮은 클래스는 제외한다(기존 PostToolUse 훅과 같은 기준). 팀 기준에 맞게 조정한다.
  if [[ "$rel" == */dto/* || "$rel" == */config/* || "$rel" == */provided/* \
        || "$name" == *Exception || "$name" == *Application || "$name" == *Constants \
        || "$name" == package-info ]]; then
    continue
  fi
  # 인터페이스, enum, record, 애노테이션 선언은 테스트할 동작이 거의 없으므로 제외한다.
  if grep -Eq '^(public[[:space:]]+)?(sealed[[:space:]]+)?(interface|enum|record|@interface)[[:space:]]' "$file"; then
    continue
  fi

  # src/main/java/a/b/Foo.java → src/test/java/a/b/FooTest.java
  relative_path="${rel#src/main/java/}"
  test_file="src/test/java/${relative_path%.java}Test.java"
  [ -f "$project_root/$test_file" ] && continue

  # 이번 세션에서 이미 알린 클래스는 다시 요구하지 않는다(사용자가 건너뛰기로 했을 수 있음).
  grep -qxF "$rel" "$state_file" && continue

  targets+=("$rel")
done <<< "$new_files"

[ ${#targets[@]} -gt 0 ] || exit 0

printf '%s\n' "${targets[@]}" >> "$state_file"

list=""
for t in "${targets[@]}"; do
  list+="- ${t}"$'\n'
done

reason="테스트가 없는 새 클래스가 있습니다:
${list}
Agent 도구로 'test-writer' 서브에이전트에게 위 클래스들의 테스트 작성을 한 번에 맡기세요. 프롬프트에는 다음을 반드시 포함합니다.
- 대상 클래스 경로 목록
- 각 클래스의 목적과 요구사항, 이 대화에서 논의한 경계 조건·실패 케이스·주의점 (서브에이전트는 이 대화를 모릅니다)
결과를 받으면 통과/실패 수와 '운영 코드 버그 의심' 항목을 사용자에게 요약해 전달하세요. 버그 의심 항목은 임의로 고치지 말고 사용자에게 확인받으세요.
사용자가 이번 작업에서 테스트를 원하지 않았거나 테스트할 로직이 없는 클래스라면, 위임하지 말고 이유를 한 줄로 알린 뒤 마치세요."

jq -n --arg r "$reason" '{decision: "block", reason: $r}'
