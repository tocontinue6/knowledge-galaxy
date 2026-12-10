(function () {
  var style = getComputedStyle(document.documentElement);
  var accent = style.getPropertyValue('--accent').trim();
  var accent2 = style.getPropertyValue('--accent2').trim();
  var ink = style.getPropertyValue('--ink').trim();
  var muted = style.getPropertyValue('--muted').trim();
  var rule = style.getPropertyValue('--rule').trim();
  var bg2 = style.getPropertyValue('--bg2').trim();

  var categories = ['认证回归', '项目回归', '助手回归', 'Agent 全链路'];
  var values = [11, 15, 22, 38];

  var chart = echarts.init(document.getElementById('chart-scripts'), null, { renderer: 'svg' });
  chart.setOption({
    animation: false,
    grid: { left: 12, right: 48, top: 16, bottom: 12, containLabel: true },
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      appendToBody: true,
      backgroundColor: bg2,
      borderColor: rule,
      textStyle: { color: ink, fontSize: 12 },
      formatter: function (params) {
        var item = params[0];
        return item.name + '：<b>' + item.value + '</b> 项通过';
      }
    },
    xAxis: {
      type: 'value',
      max: 40,
      splitLine: { lineStyle: { color: rule, type: 'dashed' } },
      axisLabel: { color: muted, fontSize: 11 },
      axisLine: { show: false },
      axisTick: { show: false }
    },
    yAxis: {
      type: 'category',
      data: categories,
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { color: ink, fontSize: 12 }
    },
    series: [
      {
        type: 'bar',
        data: values,
        barWidth: 18,
        itemStyle: {
          borderRadius: [0, 9, 9, 0],
          color: function (params) {
            return params.dataIndex === values.length - 1 ? accent : accent2;
          }
        },
        label: {
          show: true,
          position: 'right',
          color: ink,
          fontSize: 12,
          fontWeight: 600,
          formatter: '{c}'
        }
      }
    ]
  });

  window.addEventListener('resize', function () {
    chart.resize();
  });
})();
