#!/usr/bin/env bash
# 校验器契约用例：不需要 Maven、不连库、不起 Spring。
# 依赖三个东西：JDK、仓库里已编译的 target/classes（提供 BusinessException 等）、本地 m2 里的 jackson。
# 用法：bash scripts/guide-validator-probe/run.sh
set -euo pipefail
cd "$(dirname "$0")/../.."

MODULE=backend/agri-modules/yunji-content
SRC=$MODULE/src/main/java/com/sunshine/yunji/content/article/domain
OUT=${TMPDIR:-/tmp}/guide-validator-probe

JACKSON=$(find "$HOME/.m2/repository/com/fasterxml/jackson" \
  \( -name 'jackson-databind-2*.jar' -o -name 'jackson-core-2*.jar' -o -name 'jackson-annotations-2*.jar' \) \
  ! -name '*sources*' ! -name '*javadoc*' 2>/dev/null | tr '\n' ':')
if [ -z "$JACKSON" ]; then
  echo "找不到 jackson jar，先跑一次项目构建（或检查 ~/.m2）" >&2
  exit 2
fi

rm -rf "$OUT" && mkdir -p "$OUT"
javac -nowarn -d "$OUT" -cp "$MODULE/target/classes:$JACKSON" \
  "$SRC/GuideLayoutValidator.java" "$SRC/GuideStyleCompiler.java" "$SRC/GuideSentenceSplitter.java" \
  scripts/guide-validator-probe/GuideValidatorProbe.java scripts/guide-validator-probe/PlanShapeProbe.java

echo "=== 校验器规则契约 ==="
java -cp "$OUT:$MODULE/target/classes:$JACKSON" GuideValidatorProbe

echo
echo "=== StylePlan 形状契约 ==="
java -cp "$OUT:$MODULE/target/classes:$JACKSON" PlanShapeProbe
