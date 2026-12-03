#!/bin/sh

#
# Copyright © 2015-2021 the original authors.
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      https://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#
# SPDX-License-Identifier: Apache-2.0
#

##############################################################################
#
# 由 Gradle 生成的 POSIX 启动脚本。
#
# 运行要求
#
# (1) 此脚本需要兼容 POSIX 的 shell。若系统的 /bin/sh 不兼容，
#     但已安装 ksh 或 bash 等兼容的 shell，
#     请在完整命令前加上其名称，
#     例如：
#
#           ksh Gradle
#
#     BusyBox 等精简版 shell 可能缺少必要功能。
#     本脚本使用以下 POSIX shell 特性：
#     * 函数；
#     * 参数与命令展开，包括 «$var»、«${var}»、«${var:-default}»、«${var+SET}»、
#       «${var#prefix}»、«${var%suffix}» 和 «$( cmd )»；
#     * 具有可检查退出状态的复合命令，尤其是 «case»；
#     * «command»、«set»、«ulimit» 等内置命令。
#
# 修改须知
#
# (2) 此脚本面向不同的 POSIX shell，避免依赖 Bash、Ksh 等的扩展，
#     尤其是数组。
#
#     把多个参数拼进空格分隔的字符串，
#     容易造成参数解析错误和安全问题。
#     因此这里逐个将选项加入位置参数 "$@"，
#     最后原样传给 Java。
#
#     继承的环境变量 DEFAULT_JVM_OPTS、JAVA_OPTS 和 GRADLE_OPTS 需要拆词时，
#     脚本会显式处理。
#     详见对应语句旁的注释。
#
#     脚本还针对 AIX、Cygwin、Darwin、MinGW
#     和 NonStop 等系统作了适配。
#
# (3) 此脚本的来源是 Gradle 项目中的 Groovy 模板：
#       https://github.com/gradle/gradle/blob/HEAD/platforms/jvm/plugins-application/src/main/resources/org/gradle/api/internal/plugins/unixStartScript.txt
#     修改生成逻辑时请参考上述模板。
#
#     Gradle 项目主页：https://github.com/gradle/gradle/
#
##############################################################################

# 确定 APP_HOME。

# 解析符号链接，因为 $0 本身也可能是链接。
app_path=$0

# 逐级解析符号链接。
while
    APP_HOME=${app_path%"${app_path##*/}"}  # 保留路径末尾的 /；若没有目录前缀，结果为空。
    [ -h "$app_path" ]
do
    ls=$( ls -ld "$app_path" )
    link=${ls#*' -> '}
    case $link in             #(
      /*)   app_path=$link ;; #(
      *)    app_path=$APP_HOME$link ;;
    esac
done

# 此变量通常不会用到。
# shellcheck disable=SC2034
APP_BASE_NAME=${0##*/}
# 当设置了 $CDPATH 时，丢弃 cd 的标准输出（https://github.com/gradle/gradle/issues/25036）。
APP_HOME=$( cd -P "${APP_HOME:-./}" > /dev/null && printf '%s\n' "$PWD" ) || exit

# 默认使用可用的最大值；也可将 MAX_FD 设为 -1 之外的指定值。
MAX_FD=maximum

warn () {
    echo "$*"
} >&2

die () {
    echo
    echo "$*"
    echo
    exit 1
} >&2

# 操作系统标志必须取 true 或 false。
cygwin=false
msys=false
darwin=false
nonstop=false
case "$( uname )" in                #(
  CYGWIN* )         cygwin=true  ;; #(
  Darwin* )         darwin=true  ;; #(
  MSYS* | MINGW* )  msys=true    ;; #(
  NONSTOP* )        nonstop=true ;;
esac

CLASSPATH="\\\"\\\""


# 确定启动 JVM 所用的 Java 命令。
if [ -n "$JAVA_HOME" ] ; then
    if [ -x "$JAVA_HOME/jre/sh/java" ] ; then
        # AIX 上的 IBM JDK 使用不同的可执行文件路径。
        JAVACMD=$JAVA_HOME/jre/sh/java
    else
        JAVACMD=$JAVA_HOME/bin/java
    fi
    if [ ! -x "$JAVACMD" ] ; then
        die "ERROR: JAVA_HOME is set to an invalid directory: $JAVA_HOME

Please set the JAVA_HOME variable in your environment to match the
location of your Java installation."
    fi
else
    JAVACMD=java
    if ! command -v java >/dev/null 2>&1
    then
        die "ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH.

Please set the JAVA_HOME variable in your environment to match the
location of your Java installation."
    fi
fi

# 在系统允许时，提高可打开的文件描述符上限。
if ! "$cygwin" && ! "$darwin" && ! "$nonstop" ; then
    case $MAX_FD in #(
      max*)
        # POSIX sh 未规定 ulimit -H 的行为，因此要检查命令是否成功。
        # shellcheck disable=SC2039,SC3045
        MAX_FD=$( ulimit -H -n ) ||
            warn "Could not query maximum file descriptor limit"
    esac
    case $MAX_FD in  #(
      '' | soft) :;; #(
      *)
        # POSIX sh 未规定 ulimit -n 的行为，因此要检查命令是否成功。
        # shellcheck disable=SC2039,SC3045
        ulimit -n "$MAX_FD" ||
            warn "Could not set maximum file descriptor limit to $MAX_FD"
    esac
fi

# 按逆序组装传给 Java 的参数：
#   * 命令行参数
#   * 主类名
#   * 类路径参数 -classpath
#   * -D...appname 设置
#   * 模块路径 --module-path（仅在需要时使用）
#   * 环境变量 DEFAULT_JVM_OPTS、JAVA_OPTS 和 GRADLE_OPTS。

# 在 Cygwin 或 MSYS 中，启动 Java 前将路径转换为 Windows 格式。
if "$cygwin" || "$msys" ; then
    APP_HOME=$( cygpath --path --mixed "$APP_HOME" )
    CLASSPATH=$( cygpath --path --mixed "$CLASSPATH" )

    JAVACMD=$( cygpath --unix "$JAVACMD" )

    # 仅使用 /bin/sh 支持的语法逐个转换参数。
    for arg do
        if
            case $arg in                                #(
              -*)   false ;;                            # 保留选项原样 #(
              /?*)  t=${arg#/} t=/${t%%/*}              # 可能是 POSIX 文件路径
                    [ -e "$t" ] ;;                      #(
              *)    false ;;
            esac
        then
            arg=$( cygpath --path --ignore --mixed "$arg" )
        fi
        # 按参数总数循环移动位置参数，
        # 使每个参数最终回到原来的位置，
        # 并保留路径转换后的值。
        #
        # for 循环开始前已确定迭代列表，
        # 因此修改位置参数不会改变循环次数，
        # 也不会改变后续迭代中 arg 的取值。
        shift                   # 移除旧参数
        set -- "$@" "$arg"      # 追加替换后的参数
    done
fi


# 在此添加默认 JVM 选项。也可通过 JAVA_OPTS 和 GRADLE_OPTS 传入选项。
DEFAULT_JVM_OPTS='"-Xmx64m" "-Xms64m"'

# 组装传给 Java 的全部参数。
#   * DEFAULT_JVM_OPTS、JAVA_OPTS 和 optsEnvironmentVar 不可包含待执行的 shell 片段；
#     其中的 shell 特殊字符将被转义。
#   * 例如，变量值中的 ${Hostname} 不会展开，
#     命令行收到的是字面量 '${Hostname}'。

set -- \
        "-Dorg.gradle.appname=$APP_BASE_NAME" \
        -classpath "$CLASSPATH" \
        -jar "$APP_HOME/gradle/wrapper/gradle-wrapper.jar" \
        "$@"

# 缺少 xargs 时终止。
if ! command -v xargs >/dev/null 2>&1
then
    die "xargs is not available"
fi

# 使用 xargs 解析带引号的参数。
#
# -n1 每行输出一个参数，并去掉用于分组的引号和转义反斜杠。
#
# 在 Bash 中，可使用以下写法：
#
#   readarray ARGS < <( xargs -n1 <<<"$var" ) &&
#   set -- "${ARGS[@]}" "$@"
#
# 为兼容 POSIX shell，这里逐行将 xargs 的输出传给 sed，
# 为可能被 shell 解释的字符添加反斜杠，
# 再由 eval 解析这些转义，
# 同时保留各参数的边界，
# 最后用一条 set 命令设置所有参数。
#
# 若变量含有换行符或未配对的引号，
# 上述解析会失败。
#

eval "set -- $(
        printf '%s\n' "$DEFAULT_JVM_OPTS $JAVA_OPTS $GRADLE_OPTS" |
        xargs -n1 |
        sed ' s~[^-[:alnum:]+,./:=@_]~\\&~g; ' |
        tr '\n' ' '
    )" '"$@"'

exec "$JAVACMD" "$@"
