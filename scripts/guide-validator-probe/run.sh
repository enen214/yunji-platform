#!/usr/bin/env bash
# 校验器契约用例：不需要 Maven、不连库、不起 Spring。
# 依赖三个东西：JDK、仓库里已编译的 target/classes（提供 BusinessException 等）、本地 m2 里的 jackson。
# 用法：bash scripts/guide-validator-probe/run.sh
set -euo pipefail
# 本脚本把 target/classes 放进 classpath（只用来补 BusinessException 之类的依赖）。
# 那个目录若是旧的，不影响被测源码（源码每次现编且排在 -cp 最前），但依赖可能是旧签名，
# 编译失败时先看这里，别怀疑源码。
cd "$(dirname "$0")/../.."

MODULE=backend/agri-modules/yunji-content
# 依赖取自 target/classes（只补 BusinessException 之类）；它旧了不影响被测源码，但会让编译报出奇怪的签名错
echo "提示：依赖取自 $MODULE/target/classes，可能不是最新；被测的三个类每次现编。"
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
