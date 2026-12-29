# docs/adr

架构决策记录（ADR）。每个决策一个文件，命名 `NNNN-<kebab-title>.md`，四位序号只增不改。

## 模板

```markdown
# ADR-0001：<决策标题>

## 状态

Proposed | Accepted | Deprecated | Superseded by ADR-NNNN

## 背景

<问题、约束、为什么现在必须决定>

## 决策

<一句话结论 + 具体做法>

## 后果

### 正面
- ...

### 负面
- ...

## 替代方案

- <方案 B>：不选的原因

## 参考

- 代码：`<文件路径>`
- 证据：`docs/evidence/<YYYYMMDD>-<scope>/`
```

## 现状

- 历史 ADR 仍集中在 [../4_DECISIONS.md](../4_DECISIONS.md)，按本模板逐条拆分为独立文件属于后续整理项。
- 新决策直接在本目录新建文件，不再往 `4_DECISIONS.md` 追加。
