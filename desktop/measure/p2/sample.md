# 수식 시험 문서 $\alpha$

두 판이 함께 쓰는 문서. 보여야 하는 모습은 저장소의 `docs/MATH.md`에 있음

## 글 속 수식

표본 평균 $\bar{x} = \frac{1}{n}\sum_{i=1}^{n} x_i$와 표준 편차 $s$를 구합니다. 밑줄과 별표가 든 $a_i * b_i * c_i$도 그대로이고, **굵은 글 안의 $\sigma^2$**, [링크 안의 $x_1$](https://example.com), 괄호로 적은 \(\hat{\beta}_1\)도 수식입니다.

중괄호 밖의 한글 $속도 = \frac{거리}{시간}$과 글로 적은 한글 $\text{평균} = \frac{\text{합계}}{\text{개수}}$도 보입니다.

## 따로 선 수식

$$
s^2 = \frac{1}{n-1}\sum_{i=1}^{n}(x_i - \bar{x})^2
$$

한 줄로 적은 것 $$\hat{y} = \beta_0 + \beta_1 x$$ 뒤의 글

\[
\begin{pmatrix} 1 & 2 \\ 3 & 4 \end{pmatrix}
\begin{pmatrix} x \\ y \end{pmatrix} =
\begin{cases} 5 & x > 0 \\ 6 & \text{그 밖} \end{cases}
\]

$$
\begin{aligned}
\operatorname{Var}(X) &= E[(X - \mu)^2] \\
&= E[X^2] - \mu^2
\end{aligned}
\tag{1}
$$

## 긴 수식

조금 넘치는 것

$$
y = \beta_0 + \beta_1 x_1 + \beta_2 x_2 + \beta_3 x_3 + \beta_4 x_4 + \beta_5 x_5 + \beta_6 x_6 + \beta_7 x_7 + \beta_8 x_8 + \beta_9 x_9 + \beta_{10} x_{10} + \beta_{11} x_{11} + \varepsilon
$$

많이 넘치는 것

$$
z = a_1 + a_2 + a_3 + a_4 + a_5 + a_6 + a_7 + a_8 + a_9 + a_{10} + a_{11} + a_{12} + a_{13} + a_{14} + a_{15} + a_{16} + a_{17} + a_{18} + a_{19} + a_{20} + a_{21} + a_{22} + a_{23} + a_{24} + a_{25} + a_{26} + a_{27} + a_{28} + a_{29} + a_{30} + a_{31} + a_{32} + a_{33} + a_{34} + a_{35} + a_{36} + a_{37} + a_{38} + a_{39} + a_{40} + a_{41} + a_{42} + a_{43} + a_{44} + a_{45} + a_{46} + a_{47} + a_{48} + a_{49} + a_{50} + a_{51} + a_{52} + a_{53} + a_{54} + a_{55} + a_{56} + a_{57} + a_{58} + a_{59} + a_{60} = \text{끝}
$$

글 속의 긴 수식은 $y = \beta_0 + \beta_1 x_1 + \beta_2 x_2 + \beta_3 x_3 + \beta_4 x_4 + \beta_5 x_5 + \beta_6 x_6 + \beta_7 x_7 + \beta_8 x_8 + \beta_9 x_9 + \beta_{10} x_{10} + \varepsilon$처럼 줄을 바꿉니다.

## 목록, 인용, 표

- 첫째 $x^2$
- 둘째

  $$
  \int_0^1 x^2 \, dx = \frac{1}{3}
  $$

> 인용 안의 수식
>
> $$
> a > b
> $$

| 이름 | 식 | 뜻 |
| --- | --- | --- |
| 절댓값 | $|x|$ | 0에서 떨어진 거리 |
| 조건부 확률 | $P(A|B) = \frac{P(A \cap B)}{P(B)}$ | B일 때 A |

## 수식이 아닌 것

사과는 $5에서 $10 사이이고, 배는 $1,000입니다. \$x$는 글이고, 코드 `$a_i$`도 글입니다.

```python
print("$x_1$ $$y$$")
```

## 틀린 수식

괄호가 맞지 않는 $\frac{1}{2$와 모르는 명령 $\모름{x}$은 적은 글이 보이고, 뒤의 $x$는 수식입니다.

$$
\begin{matrix} 1 & 2
$$

막는 명령 $\href{https://example.com}{링크}$, $\includegraphics{https://example.com/a.png}$, $\htmlClass{v-ink}{x}$도 적은 글이 보입니다.

## 마지막 $E = mc^2$

끝
